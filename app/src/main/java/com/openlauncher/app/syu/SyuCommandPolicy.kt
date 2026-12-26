package com.openlauncher.app.syu

/**
 * Which `cmd()` the app may send, and nothing else.
 *
 * Until the Bluetooth work the bridge had no `cmd()` at all. Now it has one, and
 * this is the whole of what it lets through:
 *
 * | Module | Allowed | Why |
 * |---|---|---|
 * | 2 BT | every command | the head unit's own Bluetooth radio: dial, answer, hang up, music keys, pairing. Always a user's tap |
 * | 0 MAIN | [FinalMain.C_MIC_TYPE] only | the microphone setting, after a confirmation dialog |
 * | 7 CANBUS | **nothing** | it reaches the vehicle's bus (see [ForbiddenCanbusCommands]) |
 * | any other | nothing | not needed |
 *
 * Every command goes through [check] inside [SyuBridge.cmd]; there is no other
 * path to `IRemoteModule.cmd`.
 */
object SyuCommandPolicy {

    /** MAIN commands that may be sent: the microphone type, nothing else. */
    val ALLOWED_MAIN: Set<Int> = setOf(FinalMain.C_MIC_TYPE)

    /** Null when allowed, otherwise the reason it is refused. */
    fun check(module: Int, code: Int): String? = when (module) {
        SyuModule.BT -> null
        SyuModule.MAIN ->
            if (code in ALLOWED_MAIN) null
            else "module 0 : commande $code refusée, seule C_MIC_TYPE (${FinalMain.C_MIC_TYPE}) est autorisée"
        SyuModule.CANBUS -> "module 7 (bus du véhicule) : aucune commande, jamais"
        else -> "module $module : aucune commande autorisée"
    }
}
