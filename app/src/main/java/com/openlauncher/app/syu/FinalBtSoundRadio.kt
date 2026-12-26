package com.openlauncher.app.syu

/**
 * BT (module 2) update codes, from the vendor's FinalBt as read on this unit
 * (reverse 2026-12-25, section 7 of `car-headunit-ipc-surface`). Strings such as
 * names, numbers and ID3 tags arrive in the `strs` array of the update.
 */
object FinalBt {
    const val U_BTAV_ID3_TITLE = 0
    const val U_BTAV_ID3_ARTIST = 1
    const val U_BTAV_TOTAL_TIME = 2
    const val U_BTAV_PLAY_TRACK = 3
    const val U_BTAV_TOTAL_TRACK = 4
    const val U_PAIR_LIST = 5
    const val U_PHONE_MAC_ADDR = 6
    const val U_PHONE_NAME = 7
    const val U_PHONE_NUMBER = 8
    const val U_PHONE_STATE = 9
    const val U_HANG_CLEAR_NUM = 10
    const val U_RING_TIME = 11
    const val U_TALK_TIME = 12
    const val U_BTAV_PLAY_STATE = 13
    const val U_LOCAL_MAC_ADDR = 14
    const val U_LOCAL_NAME = 15
    const val U_PIN_CODE = 16
    const val U_BT_VER = 17
    const val U_HFP = 18
    const val U_RESET = 19
    const val U_AUTOPICK = 20
    const val U_BOOK = 22
    const val U_PHONE_TYPE = 23
    const val U_SEARCH_LIST = 24
    const val U_PAIR_RESULT = 25
    const val U_BTAV_ID3_ALBUM = 26
    const val U_BTAV_GENRE = 27
    const val U_BTAV_PLAY_TIME = 28
    const val U_PBAP_STATE = 29
    const val U_AVRCP14_SUPPORT = 30
    const val U_BT_POWER_ON = 31
    const val U_MIC_LEVEL = 32
    const val U_BTRING_PERCENT = 33
    const val U_A2DP_SINK_STATE = 34
    const val U_RECORD = 35
    const val U_UPDATE_PROGRESS = 36
    const val U_BT_MIC_MUTE = 49

    // ── Commands: getRemoteModule(2).cmd(C_…, ints, floats, strs) ──────────────
    // From the vendor's FinalBt (reverse 2026-12-25 section 7, and
    // vasyl91/FYT-Launcher-Mod com/syu/ipc/FinalBt.java for 5, 8, 9, 11, 12, 16–18).
    const val C_BTAV_PREV = 0
    const val C_BTAV_NEXT = 1
    const val C_BTAV_PLAYPAUSE = 2
    const val C_BTAV_PAUSE = 3
    const val C_BTAV_STOP = 4
    const val C_QUERY_PAIR = 5
    /** One DTMF digit during a call: ints[0] = the key (0–9, '*', '#' as their char code). */
    const val C_KEY = 6
    /** Number in strs[0]. */
    const val C_DIAL = 7
    const val C_REDIAL = 8
    /** Answer a ringing call. */
    const val C_PICKUP = 9
    const val C_HANG = 10
    const val C_REJECT_RING = 11
    const val C_NUMBER = 12
    const val C_LINK_CUT = 13
    /** Call audio: on the head unit (car) or on the phone. */
    const val C_HFP = 14
    const val C_CLEAR = 15
    const val C_DISCOVER = 20
    const val C_MIC_VOL = 22
    const val C_MIC_LEVEL = 23
    /** Connect a paired or found device: its address in strs[0]. */
    const val C_CONNECT_DEVICE = 24
    /** PBAP: phone book download. */
    const val C_DOWNLOAD_BOOK = 26
    const val C_BTAV_PLAY = 27
    /** Auto-answer, a setting (ints[0] 0/1) — not "answer now", that is [C_PICKUP]. */
    const val C_AUTOPICK = 28
    const val C_BT_POWER_ON = 29
    const val C_BT_DIAL_RECORD = 35
    const val C_BT_RING_RECORD = 36
    const val C_BT_HANG_RECORD = 37
    const val C_BT_MIC_MUTE = 50

    /** Values of [U_PBAP_STATE]. */
    const val PBAP_DISCONNECTED = 0
    const val PBAP_CONNECTED = 1
    const val PBAP_LOAD = 2
    const val PBAP_RECORD_CONNECTED = 3
    const val PBAP_RECORD_LOAD = 4

    val COMMAND_NAMES: Map<Int, String> = linkedMapOf(
        0 to "C_BTAV_PREV", 1 to "C_BTAV_NEXT", 2 to "C_BTAV_PLAYPAUSE", 3 to "C_BTAV_PAUSE",
        4 to "C_BTAV_STOP", 5 to "C_QUERY_PAIR", 6 to "C_KEY", 7 to "C_DIAL", 8 to "C_REDIAL",
        9 to "C_PICKUP", 10 to "C_HANG", 11 to "C_REJECT_RING", 12 to "C_NUMBER",
        13 to "C_LINK_CUT", 14 to "C_HFP", 15 to "C_CLEAR", 20 to "C_DISCOVER",
        22 to "C_MIC_VOL", 23 to "C_MIC_LEVEL", 24 to "C_CONNECT_DEVICE", 26 to "C_DOWNLOAD_BOOK",
        27 to "C_BTAV_PLAY", 28 to "C_AUTOPICK", 29 to "C_BT_POWER_ON", 35 to "C_BT_DIAL_RECORD",
        36 to "C_BT_RING_RECORD", 37 to "C_BT_HANG_RECORD", 50 to "C_BT_MIC_MUTE"
    )

    /** Values of [U_PHONE_STATE]. */
    const val PHONE_DISCONNECTED = 0
    const val PHONE_LINK = 1
    const val PHONE_CONNECTED = 2
    const val PHONE_DIAL = 3
    const val PHONE_RING = 4
    const val PHONE_TALK = 5
    const val PHONE_PAIR = 6
    const val PHONE_CONSOLIDATED = 7

    /** Values of [U_A2DP_SINK_STATE]. */
    const val A2DP_DISCONNECTED = 0
    const val A2DP_CONNECTING = 1
    const val A2DP_CONNECTED = 2
    const val A2DP_DISCONNECTING = 3

    fun phoneStateName(v: Int): String = when (v) {
        PHONE_DISCONNECTED -> "DISCONNECTED"
        PHONE_LINK -> "LINK"
        PHONE_CONNECTED -> "CONNECTED"
        PHONE_DIAL -> "DIAL"
        PHONE_RING -> "RING"
        PHONE_TALK -> "TALK"
        PHONE_PAIR -> "PAIR"
        PHONE_CONSOLIDATED -> "CONSOLIDATED"
        else -> "?"
    }

    fun a2dpStateName(v: Int): String = when (v) {
        A2DP_DISCONNECTED -> "DISCONNECTED"
        A2DP_CONNECTING -> "CONNECTING"
        A2DP_CONNECTED -> "CONNECTED"
        A2DP_DISCONNECTING -> "DISCONNECTING"
        else -> "?"
    }

    val NAMES: Map<Int, String> = linkedMapOf(
        0 to "U_BTAV_ID3_TITLE", 1 to "U_BTAV_ID3_ARTIST", 2 to "U_BTAV_TOTAL_TIME",
        3 to "U_BTAV_PLAY_TRACK", 4 to "U_BTAV_TOTAL_TRACK", 5 to "U_PAIR_LIST",
        6 to "U_PHONE_MAC_ADDR", 7 to "U_PHONE_NAME", 8 to "U_PHONE_NUMBER",
        9 to "U_PHONE_STATE", 10 to "U_HANG_CLEAR_NUM", 11 to "U_RING_TIME",
        12 to "U_TALK_TIME", 13 to "U_BTAV_PLAY_STATE", 14 to "U_LOCAL_MAC_ADDR",
        15 to "U_LOCAL_NAME", 16 to "U_PIN_CODE", 17 to "U_BT_VER", 18 to "U_HFP",
        19 to "U_RESET", 20 to "U_AUTOPICK", 22 to "U_BOOK", 23 to "U_PHONE_TYPE",
        24 to "U_SEARCH_LIST", 25 to "U_PAIR_RESULT", 26 to "U_BTAV_ID3_ALBUM",
        27 to "U_BTAV_GENRE", 28 to "U_BTAV_PLAY_TIME", 29 to "U_PBAP_STATE",
        30 to "U_AVRCP14_SUPPORT", 31 to "U_BT_POWER_ON", 32 to "U_MIC_LEVEL",
        33 to "U_BTRING_PERCENT", 34 to "U_A2DP_SINK_STATE", 35 to "U_RECORD",
        36 to "U_UPDATE_PROGRESS", 49 to "U_BT_MIC_MUTE"
    )
}

/**
 * SOUND (module 4) update codes, from the vendor's FinalSound
 * (vasyl91/FYT-Launcher-Mod, `com/syu/ipc/data/FinalSound.java`). U_VOL = 2 is
 * the one confirmed on the car.
 */
object FinalSound {
    const val U_SPECTRUM = 0
    const val U_MODULE_ID = 1
    const val U_VOL = 2
    const val U_MUTE = 3
    const val U_BEEP = 4
    const val U_DEF_VOL_ON_BOOT = 5
    const val U_DEF_VOL = 6
    const val U_BACKCAR_MUTE = 7
    const val U_BAL_FADE = 8
    const val U_EQ_POINT = 9
    const val U_EQ_MODE = 10
    const val U_LOUD = 11
    /** Current audio source ("sound bank"): SB_RADIO 0, SB_BTAV 3, SB_PLAYER 6, SB_NAVI 7… */
    const val U_SB = 12
    const val SB_BTPHONE = 2
    const val SB_BTAV = 3
    /** The car's own phone audio (vendor FinalSound.SB_CAR_BTPHONE). */
    const val SB_CAR_BTPHONE = 9
    const val U_AMP = 13
    const val U_NAVI_MIX = 14
    const val U_NON_NAVI_MIX_PERCENT = 15
    const val U_NAVI_MIX_PERCENT = 16

    val NAMES: Map<Int, String> = linkedMapOf(
        0 to "U_SPECTRUM", 1 to "U_MODULE_ID", 2 to "U_VOL", 3 to "U_MUTE", 4 to "U_BEEP",
        5 to "U_DEF_VOL_ON_BOOT", 6 to "U_DEF_VOL", 7 to "U_BACKCAR_MUTE", 8 to "U_BAL_FADE",
        9 to "U_EQ_POINT", 10 to "U_EQ_MODE", 11 to "U_LOUD", 12 to "U_SB", 13 to "U_AMP",
        14 to "U_NAVI_MIX", 15 to "U_NON_NAVI_MIX_PERCENT", 16 to "U_NAVI_MIX_PERCENT"
    )
}

/**
 * RADIO (module 1) update codes, from the vendor's FinalRadio
 * (vasyl91/FYT-Launcher-Mod, `com/syu/ipc/FinalRadio.java`). Not yet confirmed
 * on this unit — the verification report says whether they answer.
 */
object FinalRadio {
    const val U_BAND = 0
    const val U_FREQ = 1
    const val U_AREA = 2
    const val U_CHANNEL = 3
    const val U_CHANNEL_FREQ = 4
    const val U_PTY_ID = 5
    const val U_RDS_AF_ENABLE = 6
    const val U_RDS_TA = 7
    const val U_RDS_TP = 8
    const val U_RDS_TA_ENABLE = 9
    const val U_RDS_TEXT = 13
    const val U_RDS_CHANNEL_TEXT = 14
    const val U_RDS_ENABLE = 15
    const val U_EXTRA_FREQ_INFO = 16
    const val U_STEREO = 21
    const val U_LOC = 23
    const val U_PS_TEXT = 26

    /** Band values are an index range: AM below 65536, FM from 65536. */
    const val BAND_FM_INDEX_BEGIN = 65536

    val NAMES: Map<Int, String> = linkedMapOf(
        0 to "U_BAND", 1 to "U_FREQ", 2 to "U_AREA", 3 to "U_CHANNEL", 4 to "U_CHANNEL_FREQ",
        5 to "U_PTY_ID", 6 to "U_RDS_AF_ENABLE", 7 to "U_RDS_TA", 8 to "U_RDS_TP",
        9 to "U_RDS_TA_ENABLE", 13 to "U_RDS_TEXT", 14 to "U_RDS_CHANNEL_TEXT",
        15 to "U_RDS_ENABLE", 16 to "U_EXTRA_FREQ_INFO", 21 to "U_STEREO", 23 to "U_LOC",
        26 to "U_PS_TEXT"
    )
}
