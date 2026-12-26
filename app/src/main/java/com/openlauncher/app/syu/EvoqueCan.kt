package com.openlauncher.app.syu

/**
 * What each data id means on this unit's decoder.
 *
 * Read out of the vendor's own code rather than guessed. Of the six hundred or
 * so CAN box classes shipped, exactly one is ZHTD — which is what this unit
 * reports fitted — and it carries U_LANDROVER_LVDS_TYPE and
 * U_LANDROVER_TOUCH_TYPE, so it is the class serving this car rather than a
 * coincidence of naming.
 *
 * These are therefore names, not inferences. Watching a value move gives a
 * number and leaves the meaning to be worked out; this gives the meaning and
 * leaves only confirmation, which is a much smaller thing to be wrong about.
 *
 * Confirmation is still owed. The class is the right one, but whether every
 * signal is populated depends on the car, and an id the decoder never sends
 * looks identical to one read wrongly.
 */
object EvoqueCan {

    /** The toolkit module these belong to. */
    const val CANBUS_MODULE = SyuModule.CANBUS

    // Per-car ids of Callback_0450_ZHTD_BWM_CarUi, as validated on the Evoque
    // (docs/vehicle-data.md). They shadow FinalCanbus below 256: id 101 is the
    // right indicator here while FinalCanbus calls it U_CAR_BACKCAR, which is
    // exactly what the unit verification is there to settle.
    const val ID_DIPPED = 98
    const val ID_MAIN_BEAM = 99
    const val ID_INDICATOR_L = 100
    const val ID_INDICATOR_R = 101
    const val ID_SEATBELT = 102
    const val ID_FOOT_BRAKE = 103
    const val ID_HANDBRAKE = 104
    const val ID_SPEED = 105
    const val ID_FUEL = 106
    const val ID_ENGINE = 107
    const val ID_MILEAGE = 108
    const val ID_OUTSIDE_TEMP = 123
    const val ID_GEAR = 131
    const val ID_CAR_VOLUME = 137
    const val ID_FUEL_WARNING = 163

    // Factory-system ids of the same class (Callback_0450_ZHTD_BWM_CarUi in
    // vasyl91/FYT-Launcher-Mod). A "CarUi" decoder keeps the car's own head unit
    // alive behind the Android screen; these report what that system is doing,
    // the factory phone included. Read only, NOT yet seen on this car: the
    // Bluetooth note says what to measure. Names are the vendor's.
    /** U_CAR_UI_STATE: which UI the screen shows (factory / Android), values to measure. */
    const val ID_CAR_UI_STATE = 109
    /** U_CAR_AUDIO_STATE: the factory system's audio source, values to measure. */
    const val ID_CAR_AUDIO_STATE = 110
    /** U_CAR_VOICE_STATE: factory voice / phone audio active, values to measure. */
    const val ID_CAR_VOICE_STATE = 111
    /** U_CAR_VOL_BT: factory Bluetooth (phone) volume. */
    const val ID_CAR_VOL_BT = 118
    /** U_CAR_STATE. */
    const val ID_CAR_STATE = 136
    /** U_CAR_BT_TIME_M / _S: duration of a call on the car's own phone. */
    const val ID_CAR_BT_TIME_M = 159
    const val ID_CAR_BT_TIME_S = 160

    /** The per-car range: every id the decoder class can declare. */
    const val PER_CAR_ID_COUNT = 256

    /**
     * The block common to every CAN box, above the per-car ids. Documented to
     * 1036 by an independent implementation; the vendor sizes its array at 1200.
     */
    const val COMMON_ID_FIRST = 1000
    const val COMMON_ID_LAST = 1099

    /**
     * Signals worth showing, in the order they are worth reading.
     *
     * Deliberately not the whole class. It declares seventy-odd ids and most
     * concern a screen-replacement installation this car does not have; listing
     * them would bury the handful that answer a question.
     */
    val SIGNALS: List<Signal> = listOf(
        Signal(105, "Speed", "km/h"),
        Signal(107, "Engine", "rpm"),
        Signal(131, "Gear", "P/R/N/D"),
        // The decoder declares a volume id and this car does not send it: it
        // never appeared while every neighbouring id did. The head unit's own
        // volume lives on the sound module instead — see FinalSound.U_VOL.
        Signal(137, "Volume (not sent by this car)", ""),
        Signal(123, "Outside temp", "°C"),
        Signal(106, "Fuel remaining", ""),
        Signal(108, "Total mileage", "km"),
        Signal(104, "Handbrake", ""),
        Signal(103, "Foot brake", ""),
        Signal(102, "Seatbelt", ""),
        Signal(98, "Dipped beam", ""),
        Signal(99, "Main beam", ""),
        Signal(100, "Indicator left", ""),
        Signal(101, "Indicator right", ""),
        Signal(119, "Reversing camera type", ""),
        Signal(133, "Mute on reverse", ""),
        Signal(163, "Low fuel warning", ""),
        Signal(164, "Seatbelt warning", ""),
        Signal(109, "Head unit UI state", ""),
        Signal(132, "Jump to page", ""),
        Signal(171, "Land Rover touch type", ""),
        Signal(172, "Land Rover LVDS type", "")
    )

    private val BY_ID: Map<Int, Signal> = SIGNALS.associateBy { it.id }

    /** The Evoque name for a per-car id, or null when it is not one of the known signals. */
    fun label(id: Int): String? = BY_ID[id]?.name

    /**
     * Outside temperature, in degrees.
     *
     * Half-degree steps, confirmed against the car, with the minus-forty offset
     * automotive CAN uses almost universally — the pair puts the 127 read while
     * parked at 23.5°C. The offset is the half of this not directly confirmed:
     * were it absent the reading would sit exactly forty degrees high, which is
     * not a subtle error to spot.
     */
    fun outsideTempC(raw: Int): Double = raw / 2.0 - 40.0

    /**
     * Fuel remaining, in litres.
     *
     * Not a percentage, which is what this was assumed to be. The vendor's own
     * car-information screen formats id 106 as "%d L" with no scaling applied,
     * so the decoder sends litres outright.
     *
     * The assumption would have been believed rather than caught: a quarter of a
     * seventy litre tank reads about 17, which is a plausible percentage and a
     * badly wrong one. It survived only because the value never arrived.
     */
    fun fuelLitres(raw: Int): Int? = raw.takeIf { it in 1..200 }

    data class Signal(val id: Int, val name: String, val unit: String)
}
