package com.openlauncher.app.syu.client

import com.openlauncher.app.syu.SyuBridge
import com.openlauncher.app.syu.SyuValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * A typed view of one vendor module.
 *
 * Subscribes its ids through the shared [SyuBridge] (so it is re-registered by
 * itself after a reconnection), keeps every raw payload for diagnostics, and
 * folds each update into a typed state [S] exposed as a [StateFlow].
 *
 * Updates arrive on binder threads, several at once; [MutableStateFlow.update]
 * retries until its write lands on the state it was computed from, so a signal
 * that is sent once (outside temperature) cannot be overwritten by one that is
 * sent constantly (engine speed).
 */
abstract class SyuModuleClient<S>(
    protected val bridge: SyuBridge,
    val module: Int,
    initial: S
) {
    private val _state = MutableStateFlow(initial)
    val state: StateFlow<S> = _state

    private val _raw = MutableStateFlow<Map<Int, SyuValue>>(emptyMap())
    /** The last payload of every id that has answered. */
    val raw: StateFlow<Map<Int, SyuValue>> = _raw

    @Volatile protected var subscription: SyuBridge.Subscription? = null
        private set

    /** The ids this client subscribes to. */
    protected abstract fun ids(): Collection<Int>

    /** Folds one update into the state. Unknown ids leave it unchanged. */
    protected abstract fun reduce(state: S, id: Int, value: SyuValue): S

    open fun start() {
        if (subscription != null) return
        subscription = bridge.subscribe(module, ids()) { _, id, value ->
            _raw.update { it + (id to value) }
            _state.update { reduce(it, id, value) }
        }
    }

    open fun stop() {
        subscription?.close()
        subscription = null
    }

    /** Changes the state from the client itself (clearing a list before a new download). */
    protected fun updateState(block: (S) -> S) = _state.update(block)

    /** True when the value is a non-zero first int, null when there is no int. */
    protected fun SyuValue.flag(): Boolean? = int?.let { it != 0 }
}
