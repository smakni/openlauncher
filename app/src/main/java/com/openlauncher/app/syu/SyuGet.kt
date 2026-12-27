package com.openlauncher.app.syu

import android.os.Parcel
import com.syu.ipc.IRemoteModule

/**
 * `IRemoteModule.get()` performed by hand, with its three possible outcomes kept apart.
 *
 * The reply is decoded here rather than through the generated stub: the vendor's
 * ModuleObject is not a Parcelable, its stub writes a presence int and then the
 * three arrays inline (`writeInt(1)`, ints, floats, strings — or `writeInt(0)`
 * alone). The raw bytes are kept with every accepted reply, so that if this
 * layout turns out wrong on the unit the report still holds the evidence.
 *
 * Never called on the CANBUS module: it answers nothing there, and the vendor's
 * own app never asks it ([SyuBridge.get] enforces this).
 */
object SyuGet {

    /** Declaration order in the AIDL assigns these: cmd 1, get 2. */
    private const val TRANSACTION_GET = 2
    private const val DESCRIPTOR = "com.syu.ipc.IRemoteModule"

    sealed interface Outcome {
        /** The transaction itself failed: transact() false, or an exception. */
        data class Refused(val reason: String) : Outcome
        /** Accepted, but no value: null object, empty arrays, or an undecodable reply. */
        data class AcceptedEmpty(val detail: String, val rawHex: String) : Outcome
        data class Value(val value: SyuValue, val rawHex: String) : Outcome
        /** Deliberately not asked (module 7). */
        data class NotAsked(val reason: String) : Outcome
    }

    fun get(remote: IRemoteModule, id: Int): Outcome {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(DESCRIPTOR)
            data.writeInt(id)
            // Null, not empty: the vendor's own callers pass get(code, null, null,
            // null), and a null array (length -1) is encoded differently on the wire.
            data.writeIntArray(null)
            data.writeFloatArray(null)
            data.writeStringArray(null)

            val ok = try {
                remote.asBinder().transact(TRANSACTION_GET, data, reply, 0)
            } catch (e: Exception) {
                return Outcome.Refused("${e.javaClass.simpleName}: ${e.message}")
            }
            if (!ok) return Outcome.Refused("transact() = false")
            try {
                reply.readException()
            } catch (e: Exception) {
                return Outcome.Refused("exception distante ${e.javaClass.simpleName}: ${e.message}")
            }
            val hex = hexOf(reply)
            try {
                if (reply.dataAvail() < 4) return Outcome.AcceptedEmpty("réponse vide", hex)
                if (reply.readInt() == 0) return Outcome.AcceptedEmpty("objet null", hex)
                val value = SyuValue.of(
                    reply.createIntArray(),
                    reply.createFloatArray(),
                    reply.createStringArray()
                )
                if (value.isEmpty) Outcome.AcceptedEmpty("tableaux vides", hex)
                else Outcome.Value(value, hex)
            } catch (e: Exception) {
                Outcome.AcceptedEmpty("décodage impossible (${e.javaClass.simpleName})", hex)
            }
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    /** The reply's bytes from the current position on, without moving it. */
    private fun hexOf(reply: Parcel): String {
        val start = reply.dataPosition()
        return try {
            val bytes = reply.marshall()
            bytes.drop(start).take(MAX_HEX_BYTES).joinToString(" ") { "%02x".format(it) } +
                if (bytes.size - start > MAX_HEX_BYTES) " …" else ""
        } catch (e: Exception) {
            "?"
        } finally {
            reply.setDataPosition(start)
        }
    }

    private const val MAX_HEX_BYTES = 64

    fun describe(outcome: Outcome): String = when (outcome) {
        is Outcome.Refused -> "transaction refusée (${outcome.reason})"
        is Outcome.AcceptedEmpty -> "acceptée sans valeur (${outcome.detail}) [${outcome.rawHex}]"
        is Outcome.Value -> "valeur ${outcome.value.describe()} [${outcome.rawHex}]"
        is Outcome.NotAsked -> "non demandé (${outcome.reason})"
    }
}
