package com.openlauncher.app.syu

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import com.syu.ipc.IModuleCallback
import com.syu.ipc.IRemoteModule
import com.syu.ipc.IRemoteToolkit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The one link between the launcher and the vendor service `com.syu.ms`.
 *
 * Everything that talks to the head unit goes through here: the vehicle data,
 * the sound, Bluetooth and radio clients, and the diagnostic tools. Before this
 * there were three separate binds (the vehicle reader, the probe, the get()
 * report), each with its own idea of the flag and of what to do when the
 * service restarted.
 *
 * What it guarantees:
 * - **One bind.** By action `com.syu.ms.toolkit` with package `com.syu.ms`, the
 *   one validated on the unit (commit c838782). If that bind is refused, dies or
 *   never answers, it falls back to action `com.syu.ms` (the vendor's
 *   `FinalMain.BROADCAST_MS_ACTION`), then alternates with growing pauses.
 * - **Automatic reconnection.** A dead binder, a lost or dead binding all lead to
 *   a fresh bind, and every live [Subscription] is registered again on the new
 *   connection — callers never re-subscribe themselves.
 * - **`register(cb, id, 1)`, always.** The flag 1 is what makes the service push
 *   the value it holds right away; with 0 a value that never changes (outside
 *   temperature on a parked car) never arrives. [REGISTER_FLAG] is the only
 *   value ever passed.
 * - **Commands only where the policy allows.** [cmd] is the one path to
 *   `IRemoteModule.cmd`, and [SyuCommandPolicy] lets through the Bluetooth
 *   module (2) and the microphone setting of MAIN (0) — nothing on module 7, so
 *   nothing can reach C_CANBUS_FRAME_TO_MCU (1008/1012/1013), which writes onto
 *   the vehicle's own bus. See [ForbiddenCanbusCommands].
 * - **No `get()` on module 7.** It answers nothing on CANBUS; [get] refuses it
 *   without making the call.
 *
 * All connection state lives on one background thread, so the ~350
 * registrations made on every (re)connection never block the UI.
 */
class SyuBridge private constructor(private val app: Context) {

    /** Where the link stands, for the UI and the diagnostic screen. */
    sealed interface Link {
        data object Idle : Link
        data class Binding(val action: String, val round: Int) : Link
        data class Connected(val action: String, val sinceMs: Long, val descriptor: String?) : Link
        data class Waiting(val reason: String, val retryInMs: Long) : Link
    }

    /** What [cmd] did with a command. */
    sealed interface CmdOutcome {
        /** Handed to the bridge thread, which sends it if the link is still up. */
        data object Queued : CmdOutcome
        data class Refused(val reason: String) : CmdOutcome
    }

    /** One command, as kept for the diagnostic screen. */
    data class SentCommand(
        val atMs: Long,
        val module: Int,
        val code: Int,
        val ints: List<Int>,
        val strings: List<String>,
        val result: String
    )

    /** What happened to one `register()` call. */
    sealed interface RegisterOutcome {
        data object Registered : RegisterOutcome
        data class Refused(val reason: String) : RegisterOutcome
    }

    private val _link = MutableStateFlow<Link>(Link.Idle)
    val link: StateFlow<Link> = _link

    private val thread = HandlerThread("syu-bridge").apply { start() }
    private val handler = Handler(thread.looper)

    private val subscriptions = CopyOnWriteArrayList<Subscription>()

    @Volatile private var toolkit: IRemoteToolkit? = null
    private val modules = ConcurrentHashMap<Int, IRemoteModule>()

    // Only touched on the bridge thread.
    private var wanted = false
    private var connection: Connection? = null
    private var actionIndex = 0
    private var failedRounds = 0
    private var users = 0

    /** The last reason the link failed, kept for the diagnostic screen. */
    @Volatile var lastFailure: String? = null
        private set

    // ── Lifecycle ─────────────────────────────────────────────────────────────

    /** Starts the link if nobody held it. Pair every call with [release]. */
    fun acquire() {
        val first = synchronized(this) { users++ == 0 }
        if (first) handler.post { start() }
    }

    /** Stops the link once the last holder has let go. */
    fun release() {
        val last = synchronized(this) {
            if (users == 0) return
            --users == 0
        }
        if (last) handler.post { stop() }
    }

    private fun start() {
        if (wanted) return
        wanted = true
        failedRounds = 0
        bind()
    }

    private fun stop() {
        wanted = false
        handler.removeCallbacks(bindRunnable)
        subscriptions.forEach { unregisterAll(it) }
        connection?.dispose()
        connection = null
        dropConnection()
        _link.value = Link.Idle
    }

    // ── Subscriptions ─────────────────────────────────────────────────────────

    /**
     * Subscribes [listener] to [ids] on [module], now and after every reconnection.
     * Updates arrive on a binder thread. Close the returned subscription to stop.
     */
    fun subscribe(module: Int, ids: Collection<Int>, listener: SyuListener): Subscription {
        val sub = Subscription(module, ids.distinct(), listener)
        subscriptions += sub
        // Skipped when onConnected already registered it in the meantime:
        // registering twice would leave a callback nothing ever unregisters.
        handler.post { if (toolkit != null && !sub.closed && sub.registeredOn == null) registerAll(sub) }
        return sub
    }

    inner class Subscription internal constructor(
        val module: Int,
        val ids: List<Int>,
        private val listener: SyuListener
    ) : AutoCloseable {

        @Volatile internal var closed = false

        /** The module instance the ids are currently registered on. Bridge thread only. */
        internal var registeredOn: IRemoteModule? = null

        private val _outcomes = ConcurrentHashMap<Int, RegisterOutcome>()

        /** What each register() call answered on the current connection. */
        val outcomes: Map<Int, RegisterOutcome> get() = _outcomes

        internal fun setOutcome(id: Int, outcome: RegisterOutcome) { _outcomes[id] = outcome }
        internal fun clearOutcomes() = _outcomes.clear()

        // One callback binder for every id of the subscription, as the vendor's
        // own clients do (IpcToolkit keeps a BitSet of codes per callback).
        internal val callback = object : IModuleCallback.Stub() {
            override fun update(
                updateId: Int,
                ints: IntArray?,
                floats: FloatArray?,
                strings: Array<String>?
            ) {
                if (closed) return
                // A listener bug must not become an exception thrown back across
                // the binder into the vendor service.
                runCatching { listener.onUpdate(module, updateId, SyuValue.of(ints, floats, strings)) }
            }
        }

        /**
         * Unregisters and registers [which] again on the current connection.
         * Subscription traffic only — it asks the service to push what it holds.
         */
        fun refresh(which: Collection<Int>) {
            handler.post { if (!closed) reRegister(this, which.filter { it in ids }) }
        }

        override fun close() {
            if (closed) return
            closed = true
            subscriptions -= this
            handler.post { unregisterAll(this) }
        }
    }

    /** A snapshot of the live subscriptions, for the diagnostic screen. */
    fun subscriptionsSnapshot(): List<Subscription> = subscriptions.toList()

    private fun registerAll(sub: Subscription) {
        sub.clearOutcomes()
        val remote = module(sub.module)
        if (remote == null) {
            sub.registeredOn = null
            sub.ids.forEach {
                sub.setOutcome(it, RegisterOutcome.Refused("getRemoteModule(${sub.module}) = null"))
            }
            return
        }
        sub.registeredOn = remote
        sub.ids.forEach { id -> sub.setOutcome(id, register(remote, sub.callback, id)) }
    }

    private fun reRegister(sub: Subscription, ids: List<Int>) {
        val remote = sub.registeredOn ?: return
        if (toolkit == null) return
        ids.forEach { id ->
            runCatching { remote.unregister(sub.callback, id) }
            sub.setOutcome(id, register(remote, sub.callback, id))
        }
    }

    private fun unregisterAll(sub: Subscription) {
        val remote = sub.registeredOn ?: return
        sub.registeredOn = null
        if (toolkit == null) return
        sub.ids.forEach { id -> runCatching { remote.unregister(sub.callback, id) } }
    }

    /** The only register() call in the app, and the only flag it ever passes. */
    private fun register(remote: IRemoteModule, cb: IModuleCallback, id: Int): RegisterOutcome =
        try {
            remote.register(cb, id, REGISTER_FLAG)
            RegisterOutcome.Registered
        } catch (e: Exception) {
            RegisterOutcome.Refused("${e.javaClass.simpleName}: ${e.message}")
        }

    // ── Commands ──────────────────────────────────────────────────────────────

    private val _commands = MutableStateFlow<List<SentCommand>>(emptyList())
    /** The last [COMMAND_LOG_SIZE] commands and what came of them, newest last. */
    val commands: StateFlow<List<SentCommand>> = _commands

    /**
     * Sends `cmd(code, ints, [], strs)` to [module], if [SyuCommandPolicy] allows it.
     *
     * The only call to `IRemoteModule.cmd` in the app. Refused at once when the
     * policy says no (module 7 always) or when the service is not linked; otherwise
     * sent on the bridge thread, so a tap never waits on a binder call.
     */
    fun cmd(
        module: Int,
        code: Int,
        ints: IntArray = IntArray(0),
        strings: Array<String> = emptyArray()
    ): CmdOutcome {
        SyuCommandPolicy.check(module, code)?.let { reason ->
            log(module, code, ints, strings, "refusée : $reason")
            return CmdOutcome.Refused(reason)
        }
        if (toolkit == null) {
            log(module, code, ints, strings, "refusée : service non lié")
            return CmdOutcome.Refused("service non lié")
        }
        handler.post {
            val remote = module(module)
            val result = when {
                toolkit == null -> "perdue : service non lié"
                remote == null -> "perdue : getRemoteModule($module) = null"
                else -> try {
                    remote.cmd(code, ints, FloatArray(0), strings)
                    "envoyée"
                } catch (e: Exception) {
                    "erreur ${e.javaClass.simpleName}: ${e.message}"
                }
            }
            log(module, code, ints, strings, result)
        }
        return CmdOutcome.Queued
    }

    private fun log(module: Int, code: Int, ints: IntArray, strings: Array<String>, result: String) {
        val entry = SentCommand(System.currentTimeMillis(), module, code, ints.toList(), strings.toList(), result)
        synchronized(_commands) {
            _commands.value = (_commands.value + entry).takeLast(COMMAND_LOG_SIZE)
        }
    }

    // ── Reads ─────────────────────────────────────────────────────────────────

    /**
     * A synchronous `get()`, with refused / accepted-empty / value kept apart.
     * Blocking binder call: never on the main thread. Never sent to module 7.
     */
    fun get(module: Int, id: Int): SyuGet.Outcome {
        if (module == SyuModule.CANBUS) {
            return SyuGet.Outcome.NotAsked("get() n'est jamais appelé sur le module 7")
        }
        if (toolkit == null) return SyuGet.Outcome.Refused("service non lié")
        val remote = module(module)
            ?: return SyuGet.Outcome.Refused("getRemoteModule($module) = null")
        return SyuGet.get(remote, id)
    }

    /** Whether getRemoteModule answers for [module] on the current connection. */
    fun hasModule(module: Int): Boolean = module(module) != null

    private fun module(code: Int): IRemoteModule? {
        modules[code]?.let { return it }
        val tk = toolkit ?: return null
        val remote = runCatching { tk.getRemoteModule(code) }.getOrNull() ?: return null
        modules[code] = remote
        return remote
    }

    // ── Binding ───────────────────────────────────────────────────────────────

    private val bindRunnable = Runnable { bind() }

    private fun bind() {
        if (!wanted || connection != null) return
        val action = ACTIONS[actionIndex]
        val conn = Connection(action)
        connection = conn
        _link.value = Link.Binding(action, failedRounds + 1)
        val intent = Intent(action).setPackage(PACKAGE)
        val accepted = runCatching {
            app.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        }.getOrElse { e ->
            fail("bindService($action) a levé ${e.javaClass.simpleName}")
            return
        }
        if (!accepted) {
            fail("bindService($action) refusé")
            return
        }
        handler.postDelayed(conn.timeout, CONNECT_TIMEOUT_MS)
    }

    /** Drops the current attempt and tries the other action, pausing after each full round. */
    private fun fail(reason: String) {
        lastFailure = reason
        connection?.dispose()
        connection = null
        dropConnection()
        if (!wanted) return
        actionIndex = (actionIndex + 1) % ACTIONS.size
        val delay = if (actionIndex == 0) {
            failedRounds++
            BACKOFF_MS[minOf(failedRounds - 1, BACKOFF_MS.lastIndex)]
        } else 0L
        _link.value = Link.Waiting(reason, delay)
        handler.removeCallbacks(bindRunnable)
        handler.postDelayed(bindRunnable, delay)
    }

    private fun onConnected(conn: Connection, binder: IBinder?) {
        handler.removeCallbacks(conn.timeout)
        handler.removeCallbacks(conn.reconnectWatchdog)
        val tk = binder?.let { runCatching { IRemoteToolkit.Stub.asInterface(it) }.getOrNull() }
        if (binder == null || tk == null) {
            fail("binder nul pour ${conn.action}")
            return
        }
        modules.clear()
        toolkit = tk
        conn.linkDeath(binder)
        failedRounds = 0
        _link.value = Link.Connected(
            action = conn.action,
            sinceMs = System.currentTimeMillis(),
            descriptor = runCatching { binder.interfaceDescriptor }.getOrNull()
        )
        subscriptions.forEach { if (!it.closed) registerAll(it) }
    }

    /**
     * The service went away. Android normally restarts it and calls
     * onServiceConnected again on the same binding; if that has not happened
     * within [RECONNECT_GRACE_MS], the binding is thrown away and rebuilt.
     */
    private fun onLost(conn: Connection, reason: String) {
        dropConnection()
        lastFailure = reason
        _link.value = Link.Waiting(reason, RECONNECT_GRACE_MS)
        handler.removeCallbacks(conn.reconnectWatchdog)
        handler.postDelayed(conn.reconnectWatchdog, RECONNECT_GRACE_MS)
    }

    private fun dropConnection() {
        toolkit = null
        modules.clear()
        subscriptions.forEach { it.registeredOn = null }
    }

    private inner class Connection(val action: String) : ServiceConnection {
        private var disposed = false
        private var linkedBinder: IBinder? = null

        val timeout = Runnable {
            if (connection === this && toolkit == null) {
                fail("aucune réponse de $action en ${CONNECT_TIMEOUT_MS / 1000} s")
            }
        }

        val reconnectWatchdog = Runnable {
            if (connection === this && toolkit == null) {
                fail("pas de reconnexion automatique après la perte du service")
            }
        }

        private val death = IBinder.DeathRecipient {
            handler.post { if (connection === this) onLost(this, "binder mort") }
        }

        fun linkDeath(binder: IBinder) {
            unlinkDeath()
            if (runCatching { binder.linkToDeath(death, 0) }.isSuccess) linkedBinder = binder
        }

        private fun unlinkDeath() {
            linkedBinder?.let { b -> runCatching { b.unlinkToDeath(death, 0) } }
            linkedBinder = null
        }

        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            handler.post { if (connection === this && !disposed) onConnected(this, service) }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            handler.post { if (connection === this) onLost(this, "service déconnecté") }
        }

        override fun onBindingDied(name: ComponentName?) {
            handler.post { if (connection === this) fail("liaison morte ($action)") }
        }

        override fun onNullBinding(name: ComponentName?) {
            handler.post { if (connection === this) fail("le service a rendu un binder nul ($action)") }
        }

        fun dispose() {
            if (disposed) return
            disposed = true
            handler.removeCallbacks(timeout)
            handler.removeCallbacks(reconnectWatchdog)
            unlinkDeath()
            runCatching { app.unbindService(this) }
        }
    }

    companion object {
        const val PACKAGE = "com.syu.ms"

        /** Validated on the unit: the action, with the package set. */
        const val ACTION_TOOLKIT = "com.syu.ms.toolkit"

        /** The vendor's FinalMain.BROADCAST_MS_ACTION, tried when the first fails. */
        const val ACTION_MS = "com.syu.ms"

        val ACTIONS = listOf(ACTION_TOOLKIT, ACTION_MS)

        /** "Push what you hold now". The only flag this app ever registers with. */
        const val REGISTER_FLAG = 1

        private const val COMMAND_LOG_SIZE = 40

        private const val CONNECT_TIMEOUT_MS = 6_000L
        private const val RECONNECT_GRACE_MS = 8_000L
        private val BACKOFF_MS = longArrayOf(2_000L, 5_000L, 10_000L, 30_000L)

        @Volatile private var instance: SyuBridge? = null

        /** The process-wide bridge. */
        fun get(context: Context): SyuBridge =
            instance ?: synchronized(this) {
                instance ?: SyuBridge(context.applicationContext).also { instance = it }
            }
    }
}
