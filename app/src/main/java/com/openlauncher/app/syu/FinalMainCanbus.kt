package com.openlauncher.app.syu

/**
 * Module codes for `IRemoteToolkit.getRemoteModule(code)`, from the vendor's
 * FinalMainServer (reverse of 2026-12-25, `car-headunit-ipc-surface`).
 */
object SyuModule {
    const val MAIN = 0
    const val RADIO = 1
    const val BT = 2
    const val DVD = 3
    const val SOUND = 4
    const val IPOD = 5
    const val TV = 6
    const val CANBUS = 7
    const val TPMS = 8
    const val DVR = 9
    const val STEER = 10
    /** OBD on this unit according to the repository; no constants published. */
    const val OBD = 12
    const val CANUP = 14
    const val AMP = 15
    const val GSENSOR = 17

    fun name(code: Int): String = when (code) {
        MAIN -> "MAIN"
        RADIO -> "RADIO"
        BT -> "BT"
        DVD -> "DVD"
        SOUND -> "SOUND"
        IPOD -> "IPOD"
        TV -> "TV"
        CANBUS -> "CANBUS"
        TPMS -> "TPMS"
        DVR -> "DVR"
        STEER -> "STEER"
        OBD -> "OBD"
        CANUP -> "CANUP"
        AMP -> "AMP"
        GSENSOR -> "GSENSOR"
        else -> "module $code"
    }
}

/** MAIN (module 0) update/read codes, from the vendor's FinalMain (reverse 2026-12-25). */
object FinalMain {
    /**
     * C_MIC_TYPE (command 71 of MAIN, from this unit's own FinalMain in the reverse).
     * Read back through [U_MIC_TYPE] (107). What each value selects is NOT in any
     * source we have: the vendor launcher sources carry no C_MIC_TYPE at all. The
     * only command of module 0 this app may send (see SyuCommandPolicy).
     */
    const val C_MIC_TYPE = 71

    /** Source ids (U_APP_ID / FinalMain.APP_ID_*), vasyl91/FYT-Launcher-Mod. */
    const val APP_ID_BTPHONE = 2
    const val APP_ID_BTAV = 3
    /** The car's own (factory) phone, shown by the canbus app while U_CAR_BT_ON is 1. */
    const val APP_ID_CAR_BTPHONE = 12

    const val U_APP_ID = 0
    const val U_MCU_ON = 1
    const val U_STANDBY = 2
    const val U_BLACK_SCREEN = 3
    const val U_LAMPLET = 4
    const val U_ANY_KEY_BOOT = 5
    const val U_NAVI_ON_BOOT = 6
    const val U_HANDBRAKE = 7
    const val U_HANDBRAKE_ENABLE = 8
    const val U_EXIST_SD1_ON_ARM = 9
    const val U_EXIST_SD2_ON_ARM = 10
    const val U_EXIST_USB_ON_ARM = 11
    const val U_BACKCAR = 12
    const val U_RADAR = 13
    const val U_RADAR_FL = 14
    const val U_RADAR_FML = 15
    const val U_RADAR_FMR = 16
    const val U_RADAR_FR = 17
    const val U_RADAR_RL = 18
    const val U_RADAR_RML = 19
    const val U_RADAR_RMR = 20
    const val U_RADAR_RR = 21
    const val U_BACKCAR_RADAR = 22
    const val U_BACKCAR_TRACK_ENABLE = 23
    const val U_BACKCAR_MIRROR = 24
    const val U_CUT_ACC_POWER = 25
    const val U_OSD_TIME = 26
    const val U_BACKCAR_RADAR_ENABLE = 27
    const val U_NAVI_PACKAGE = 28
    const val U_LAMPLET_BY_TIME = 29
    const val U_RESERVE = 30
    const val U_BRIGHT_LEVEL = 31
    const val U_BRIGHT_LEVEL_DAY = 32
    const val U_BRIGHT_LEVEL_NIGHT = 33
    const val U_MCU_VER = 34
    const val U_MCU_SERIAL = 35
    const val U_AUTO_BLACK_SCREEN = 36
    const val U_PLAYER_CMD = 37
    const val U_MCU_POWER_OPTION = 38
    const val U_APP_VISIBILITY = 39
    const val U_TEMP_OUT = 40
    const val U_STEER_ANGLE = 41
    const val U_VA_CMD = 42
    const val U_ARM_SLEEP_WAKEUP = 43
    const val U_RESERVE2 = 44
    const val U_TIP = 45
    const val U_MCU_ERROR_CODE = 46
    const val U_BACKCAR_TYPE = 47
    const val U_TIP_MCU_UPGRADE = 48
    const val U_ID3_TITLE = 49
    const val U_ACC_ON = 50
    const val U_PANEL_KEY_TYPE = 51
    const val U_LAMPLET_ON_BOOT = 52
    const val U_LAMPLET_ON_ALWAYS = 53
    const val U_LAMPLET_COLOR_CTRL = 54
    const val U_PANORAMA_ON = 55
    const val U_FAN_CYCLE = 56
    const val U_VA_AUDIO_OCCUPIED = 57
    const val U_MIRROR_UP_DOWN = 58
    const val U_MCU_REQUEST_VIDEO = 59
    const val U_MCU_DIEECTION_KEY = 60
    const val U_RESET_ARM_LATER = 61
    const val U_MCU_BOOT_ON = 62
    const val U_PANEL_KEY_TYPE_CNT = 63
    const val U_GUESTURE = 64
    const val U_HOST_BACKCAR_ENABLE = 65
    const val U_CUTACC_TURNOFF_LCDC = 66
    const val U_ECARLINK_ON = 67
    const val U_REQUEST_CAMERA = 68
    const val U_SIGNAL_ON = 69
    const val U_SIGNAL_NTSC_PAL = 70
    const val U_CUTACC_DELAY_CLOSE_SCREEN = 71
    const val U_AIR_CONTROL_SUPPORT_CMD = 72
    const val U_AUX_ENABLE = 73
    const val U_PLAY_STATUS = 74
    const val U_RADAR_POWER = 75
    const val U_SLEEP_AIRPLANE = 76
    const val U_SCREEN_TOUCH_EVENT = 77
    const val U_LAMPLET_CLEAN_ON = 78
    const val U_AMBIENT_LIGHT = 79
    const val U_SHOW_FLASH_WRITE_ON = 80
    const val U_BACKCAR_360_CAMERA = 81
    const val U_MCU_PANEL_KEY_ENABLE = 82
    const val U_360CAMERA_BACKCAR_ENABLE = 83
    const val U_SPI_OSD_VER = 84
    const val U_SPI_MCU_VER = 85
    const val U_RADAR_PARK_ENABLE = 86
    const val U_TRUNK_CONTROL_STATE = 87
    const val U_START_STOP_ENABLE = 88
    const val U_ROLL_KEY_TYPE = 89
    const val U_RADAR_RSF = 90
    const val U_RADAR_RSMF = 91
    const val U_RADAR_RSMB = 92
    const val U_RADAR_RSB = 93
    const val U_RADAR_LSF = 94
    const val U_RADAR_LSMF = 95
    const val U_RADAR_LSMB = 96
    const val U_RADAR_LSB = 97
    const val U_CNC_AUX_ENABLE = 98
    const val U_LED_COLOR = 99
    const val U_USB_ERROR_ENABLE = 100
    const val U_GPS_SPEED = 101
    const val U_TRACK_REVERES_ENABLE = 102
    const val U_SYSTEM_SLEEP_STATE = 103
    const val U_VA_AUDIO_OCCUPIED_TO_APP = 104
    const val U_VIDEO_OUTPUT_PARAMETERS = 105
    const val U_MCU_MEMORY_CONTROL = 106
    const val U_MIC_TYPE = 107
    const val U_VIDEO_AUX_TV = 108
    const val U_VCOM_VATAGE = 109
    const val U_BLACK_STANDBY = 110
    const val U_NAVI_SOUND = 111
    const val U_AUX_IPOD_AUDIO_CHANNEL = 112
    const val U_NAVI_TOP = 113
    const val U_CAR_BATTERY_VATAGE = 114
    const val U_CORE_BOARD_CURRENT = 115
    const val U_AVDD = 116
    const val U_STATUS_SCREENSHOTS_ENABLE = 117
    const val U_USB_INDEX = 118
    const val U_CAMERA_VOTAGE = 119
    const val U_STEER_TYPE = 120
    const val U_CAMERA_AHD_ENABLE = 121
    const val U_RESERVING_TPYE = 122
    const val U_HJ_BAIDU_TOP = 198
    const val U_HJ_AUD_TOP_APP = 200
    const val U_CNT_MAX = 256

    /** Every name above by value, for diagnostics. First name wins on a shared value. */
    val NAMES: Map<Int, String> = linkedMapOf(
        0 to "U_APP_ID",
        1 to "U_MCU_ON",
        2 to "U_STANDBY",
        3 to "U_BLACK_SCREEN",
        4 to "U_LAMPLET",
        5 to "U_ANY_KEY_BOOT",
        6 to "U_NAVI_ON_BOOT",
        7 to "U_HANDBRAKE",
        8 to "U_HANDBRAKE_ENABLE",
        9 to "U_EXIST_SD1_ON_ARM",
        10 to "U_EXIST_SD2_ON_ARM",
        11 to "U_EXIST_USB_ON_ARM",
        12 to "U_BACKCAR",
        13 to "U_RADAR",
        14 to "U_RADAR_FL",
        15 to "U_RADAR_FML",
        16 to "U_RADAR_FMR",
        17 to "U_RADAR_FR",
        18 to "U_RADAR_RL",
        19 to "U_RADAR_RML",
        20 to "U_RADAR_RMR",
        21 to "U_RADAR_RR",
        22 to "U_BACKCAR_RADAR",
        23 to "U_BACKCAR_TRACK_ENABLE",
        24 to "U_BACKCAR_MIRROR",
        25 to "U_CUT_ACC_POWER",
        26 to "U_OSD_TIME",
        27 to "U_BACKCAR_RADAR_ENABLE",
        28 to "U_NAVI_PACKAGE",
        29 to "U_LAMPLET_BY_TIME",
        30 to "U_RESERVE",
        31 to "U_BRIGHT_LEVEL",
        32 to "U_BRIGHT_LEVEL_DAY",
        33 to "U_BRIGHT_LEVEL_NIGHT",
        34 to "U_MCU_VER",
        35 to "U_MCU_SERIAL",
        36 to "U_AUTO_BLACK_SCREEN",
        37 to "U_PLAYER_CMD",
        38 to "U_MCU_POWER_OPTION",
        39 to "U_APP_VISIBILITY",
        40 to "U_TEMP_OUT",
        41 to "U_STEER_ANGLE",
        42 to "U_VA_CMD",
        43 to "U_ARM_SLEEP_WAKEUP",
        44 to "U_RESERVE2",
        45 to "U_TIP",
        46 to "U_MCU_ERROR_CODE",
        47 to "U_BACKCAR_TYPE",
        48 to "U_TIP_MCU_UPGRADE",
        49 to "U_ID3_TITLE",
        50 to "U_ACC_ON",
        51 to "U_PANEL_KEY_TYPE",
        52 to "U_LAMPLET_ON_BOOT",
        53 to "U_LAMPLET_ON_ALWAYS",
        54 to "U_LAMPLET_COLOR_CTRL",
        55 to "U_PANORAMA_ON",
        56 to "U_FAN_CYCLE",
        57 to "U_VA_AUDIO_OCCUPIED",
        58 to "U_MIRROR_UP_DOWN",
        59 to "U_MCU_REQUEST_VIDEO",
        60 to "U_MCU_DIEECTION_KEY",
        61 to "U_RESET_ARM_LATER",
        62 to "U_MCU_BOOT_ON",
        63 to "U_PANEL_KEY_TYPE_CNT",
        64 to "U_GUESTURE",
        65 to "U_HOST_BACKCAR_ENABLE",
        66 to "U_CUTACC_TURNOFF_LCDC",
        67 to "U_ECARLINK_ON",
        68 to "U_REQUEST_CAMERA",
        69 to "U_SIGNAL_ON",
        70 to "U_SIGNAL_NTSC_PAL",
        71 to "U_CUTACC_DELAY_CLOSE_SCREEN",
        72 to "U_AIR_CONTROL_SUPPORT_CMD",
        73 to "U_AUX_ENABLE",
        74 to "U_PLAY_STATUS",
        75 to "U_RADAR_POWER",
        76 to "U_SLEEP_AIRPLANE",
        77 to "U_SCREEN_TOUCH_EVENT",
        78 to "U_LAMPLET_CLEAN_ON",
        79 to "U_AMBIENT_LIGHT",
        80 to "U_SHOW_FLASH_WRITE_ON",
        81 to "U_BACKCAR_360_CAMERA",
        82 to "U_MCU_PANEL_KEY_ENABLE",
        83 to "U_360CAMERA_BACKCAR_ENABLE",
        84 to "U_SPI_OSD_VER",
        85 to "U_SPI_MCU_VER",
        86 to "U_RADAR_PARK_ENABLE",
        87 to "U_TRUNK_CONTROL_STATE",
        88 to "U_START_STOP_ENABLE",
        89 to "U_ROLL_KEY_TYPE",
        90 to "U_RADAR_RSF",
        91 to "U_RADAR_RSMF",
        92 to "U_RADAR_RSMB",
        93 to "U_RADAR_RSB",
        94 to "U_RADAR_LSF",
        95 to "U_RADAR_LSMF",
        96 to "U_RADAR_LSMB",
        97 to "U_RADAR_LSB",
        98 to "U_CNC_AUX_ENABLE",
        99 to "U_LED_COLOR",
        100 to "U_USB_ERROR_ENABLE",
        101 to "U_GPS_SPEED",
        102 to "U_TRACK_REVERES_ENABLE",
        103 to "U_SYSTEM_SLEEP_STATE",
        104 to "U_VA_AUDIO_OCCUPIED_TO_APP",
        105 to "U_VIDEO_OUTPUT_PARAMETERS",
        106 to "U_MCU_MEMORY_CONTROL",
        107 to "U_MIC_TYPE",
        108 to "U_VIDEO_AUX_TV",
        109 to "U_VCOM_VATAGE",
        110 to "U_BLACK_STANDBY",
        111 to "U_NAVI_SOUND",
        112 to "U_AUX_IPOD_AUDIO_CHANNEL",
        113 to "U_NAVI_TOP",
        114 to "U_CAR_BATTERY_VATAGE",
        115 to "U_CORE_BOARD_CURRENT",
        116 to "U_AVDD",
        117 to "U_STATUS_SCREENSHOTS_ENABLE",
        118 to "U_USB_INDEX",
        119 to "U_CAMERA_VOTAGE",
        120 to "U_STEER_TYPE",
        121 to "U_CAMERA_AHD_ENABLE",
        122 to "U_RESERVING_TPYE",
        198 to "U_HJ_BAIDU_TOP",
        200 to "U_HJ_AUD_TOP_APP",
        256 to "U_CNT_MAX"
    )
}

/** CANBUS (module 7) update codes, from the vendor's FinalCanbus (reverse 2026-12-25). Ids below 256 are redefined per car: see [EvoqueCan]. */
object FinalCanbus {
    const val U_CARINFO_TIME = 49
    const val U_CARINFO_LANE_DEVIATION_SYS_STATE = 64
    const val U_CARINFO_CRASH_SWITCH = 65
    const val U_CARINFO_360_WORK_STATE = 67
    const val U_CARINFO_ACC_WORK_MODE = 69
    const val U_CARINFO_AUTO_BRAKE_ASSIST_SWITCH = 78
    const val U_CARINFO_SUPERFASTCHARGE_STATE = 87
    const val U_CARINFO_SUPERFASTCHARGE_NUMBER = 88
    const val U_CARINFO_NONSLIP_STATE = 98
    const val U_CARINFO_STARTPROMPT = 99
    const val U_CAR_BACKCAR = 101
    const val U_CARINFO_NONSLIP_STATE_ENABLE = 102
    const val U_CARINFO_INCAR_AUTOVENTILATION_ONOFF = 104
    const val U_CARINFO_INCAR_AUTOVENTILATION_ENABLE = 105
    const val U_CARINFO_BCM_ENABLE = 106
    const val U_CARINFO_INCAR_AUTOLOCK_ONOFF = 107
    const val U_CARINFO_NONSLIP_STATE_NEW = 111
    const val U_CARINFO_RAMP_START = 114
    const val U_CANBUS_ID = 1000
    const val U_MISC_BEGIN = 1000
    const val U_AIR_WINDOW_ENABLE = 1001
    const val U_DOOR_WINDOW_ENABLE = 1002
    const val U_DRIVER_ON_RIGHT = 1003
    const val U_EXIST_DOOR = 1004
    const val U_CANBUS_VER = 1005
    const val U_TIP_ID = 1006
    const val U_EXIST_AIR = 1007
    const val U_SHOW_AIR_WINDOW = 1008
    const val U_EXIST_PANORAMA = 1009
    const val U_MCU_CANBUS_SUPPORT_CNT = 1010
    const val U_SHOW_DOOR_WINDOW = 1011
    const val U_EXIST_TEMP_OUT = 1012
    const val U_CAMERA_MODE = 1013
    const val U_AIR_CONTROL_PAGE = 1014
    const val U_CAR_BT_ON = 1015
    const val U_EXIST_CAR_RADIO = 1016
    const val U_RIGHT_CAMERA_ON_OFF = 1017
    const val U_EXIST_AIR_CONTROL = 1018
    const val U_CANBUS_FRAME_TO_UI = 1019
    const val U_RIGHT_CAMERA_STATE = 1020
    const val U_ORI_CARBACK = 1021
    const val U_ONSTAR_SYNC_ON = 1022
    const val U_CANBUS_AIR_VER = 1023
    const val U_CANBUS_FRAME_TO_MTU = 1024
    const val U_CANBUS_SLAVECAR_TOUCH_CALI = 1025
    const val U_CANBUS_SLAVECAR_BACKLIGHT = 1026
    const val U_CANBUS_PM25_CAR_IN = 1027
    const val U_CANBUS_PM25_CAR_OUT = 1028
    const val U_CANBUS_PM25_ENABLE = 1029
    const val U_SHOW_BACKCAR_HOST = 1030
    const val U_CUR_SPEED = 1031
    const val U_ENGINE_SPEED = 1032
    const val U_GPS_ANGLE = 1033
    const val U_EXIST_CAR_DVR = 1034
    const val U_EXIST_CAR_ROTATING = 1035
    const val U_HIDE_RADIO = 1036
    const val U_UISERVR_TYPE = 1037
    const val U_PARK_MODE = 1039
    const val U_REAR_MOVE_TYPE = 1040
    const val U_CNT_MAX = 1200

    /** Every name above by value, for diagnostics. First name wins on a shared value. */
    val NAMES: Map<Int, String> = linkedMapOf(
        49 to "U_CARINFO_TIME",
        64 to "U_CARINFO_LANE_DEVIATION_SYS_STATE",
        65 to "U_CARINFO_CRASH_SWITCH",
        67 to "U_CARINFO_360_WORK_STATE",
        69 to "U_CARINFO_ACC_WORK_MODE",
        78 to "U_CARINFO_AUTO_BRAKE_ASSIST_SWITCH",
        87 to "U_CARINFO_SUPERFASTCHARGE_STATE",
        88 to "U_CARINFO_SUPERFASTCHARGE_NUMBER",
        98 to "U_CARINFO_NONSLIP_STATE",
        99 to "U_CARINFO_STARTPROMPT",
        101 to "U_CAR_BACKCAR",
        102 to "U_CARINFO_NONSLIP_STATE_ENABLE",
        104 to "U_CARINFO_INCAR_AUTOVENTILATION_ONOFF",
        105 to "U_CARINFO_INCAR_AUTOVENTILATION_ENABLE",
        106 to "U_CARINFO_BCM_ENABLE",
        107 to "U_CARINFO_INCAR_AUTOLOCK_ONOFF",
        111 to "U_CARINFO_NONSLIP_STATE_NEW",
        114 to "U_CARINFO_RAMP_START",
        1000 to "U_CANBUS_ID",
        1001 to "U_AIR_WINDOW_ENABLE",
        1002 to "U_DOOR_WINDOW_ENABLE",
        1003 to "U_DRIVER_ON_RIGHT",
        1004 to "U_EXIST_DOOR",
        1005 to "U_CANBUS_VER",
        1006 to "U_TIP_ID",
        1007 to "U_EXIST_AIR",
        1008 to "U_SHOW_AIR_WINDOW",
        1009 to "U_EXIST_PANORAMA",
        1010 to "U_MCU_CANBUS_SUPPORT_CNT",
        1011 to "U_SHOW_DOOR_WINDOW",
        1012 to "U_EXIST_TEMP_OUT",
        1013 to "U_CAMERA_MODE",
        1014 to "U_AIR_CONTROL_PAGE",
        1015 to "U_CAR_BT_ON",
        1016 to "U_EXIST_CAR_RADIO",
        1017 to "U_RIGHT_CAMERA_ON_OFF",
        1018 to "U_EXIST_AIR_CONTROL",
        1019 to "U_CANBUS_FRAME_TO_UI",
        1020 to "U_RIGHT_CAMERA_STATE",
        1021 to "U_ORI_CARBACK",
        1022 to "U_ONSTAR_SYNC_ON",
        1023 to "U_CANBUS_AIR_VER",
        1024 to "U_CANBUS_FRAME_TO_MTU",
        1025 to "U_CANBUS_SLAVECAR_TOUCH_CALI",
        1026 to "U_CANBUS_SLAVECAR_BACKLIGHT",
        1027 to "U_CANBUS_PM25_CAR_IN",
        1028 to "U_CANBUS_PM25_CAR_OUT",
        1029 to "U_CANBUS_PM25_ENABLE",
        1030 to "U_SHOW_BACKCAR_HOST",
        1031 to "U_CUR_SPEED",
        1032 to "U_ENGINE_SPEED",
        1033 to "U_GPS_ANGLE",
        1034 to "U_EXIST_CAR_DVR",
        1035 to "U_EXIST_CAR_ROTATING",
        1036 to "U_HIDE_RADIO",
        1037 to "U_UISERVR_TYPE",
        1039 to "U_PARK_MODE",
        1040 to "U_REAR_MOVE_TYPE",
        1200 to "U_CNT_MAX"
    )
}

/**
 * What this layer never sends to the CANBUS module.
 *
 * Listed so the reason is next to the numbers: these push a raw frame through the
 * MCU onto the vehicle's own bus. [SyuCommandPolicy] refuses every command on
 * module 7, so they cannot be sent from here; the list exists for reviewers and
 * for the report.
 */
object ForbiddenCanbusCommands {
    const val C_CANBUS_FRAME_TO_MCU = 1008
    const val C_CANBUS_FRAME_TO_MTU = 1012
    const val C_CANBUS_FRAME_TO_MCU_0X10 = 1013
    val ALL = setOf(C_CANBUS_FRAME_TO_MCU, C_CANBUS_FRAME_TO_MTU, C_CANBUS_FRAME_TO_MCU_0X10)
}
