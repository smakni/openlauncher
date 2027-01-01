package com.openlauncher.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.openlauncher.app.model.FuelType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "launcher_settings")

class SettingsRepository(private val context: Context) {

    private val gson = Gson()

    private object Keys {
        val VEHICLE_NAME       = stringPreferencesKey("vehicle_name")
        val ACCENT_COLOR       = intPreferencesKey("accent_color")
        val BG_COLOR           = intPreferencesKey("bg_color")
        val FONT_COLOR         = intPreferencesKey("font_color")
        val WALLPAPER_URI      = stringPreferencesKey("wallpaper_uri")
        val FONT_BOLD          = booleanPreferencesKey("font_bold")
        val TEXT_SCALE         = floatPreferencesKey("text_scale")
        val UI_SCALE           = floatPreferencesKey("ui_scale")
        val CLOCK_STYLE        = stringPreferencesKey("clock_style")
        val UNIT_SYSTEM        = stringPreferencesKey("unit_system")
        val APP_FONT           = stringPreferencesKey("app_font")
        val SHOW_WEATHER       = booleanPreferencesKey("show_weather")
        val SHOW_CLOCK         = booleanPreferencesKey("show_clock")
        val SHOW_TELEMETRY     = booleanPreferencesKey("show_telemetry")
        val SHOW_NOW_PLAYING   = booleanPreferencesKey("show_now_playing")
        val SHOW_ALTIMETER     = booleanPreferencesKey("show_altimeter")
        val SHOW_SPEEDOMETER   = booleanPreferencesKey("show_speedometer")
        val SHORTCUTS_JSON     = stringPreferencesKey("shortcuts_json")
        val RECENT_DESTINATIONS_JSON = stringPreferencesKey("recent_destinations_json")
        val WIDGET_LAYOUT_JSON = stringPreferencesKey("widget_layout_json")
        val CAR_PLAY_PACKAGE      = stringPreferencesKey("car_play_package")
        val ANDROID_AUTO_PACKAGE  = stringPreferencesKey("android_auto_package")
        val USE_GRADIENT          = booleanPreferencesKey("use_gradient")
        val GRADIENT_END_COLOR    = intPreferencesKey("gradient_end_color")
        val WALLPAPER_DIM         = floatPreferencesKey("wallpaper_dim")
        val RIGHT_HAND_DRIVE      = booleanPreferencesKey("right_hand_drive") // kept for migration
        val SIDEBAR_POSITION           = stringPreferencesKey("sidebar_position")
        val BOTTOM_BAR_SHORTCUTS_RIGHT = booleanPreferencesKey("bottom_bar_shortcuts_right")
        val DAY_NIGHT_MODE        = stringPreferencesKey("day_night_mode")
        val SHOW_PIP              = booleanPreferencesKey("show_pip")
        val PIP_APP_PACKAGE       = stringPreferencesKey("pip_app_package")
        val RADIO_PACKAGE         = stringPreferencesKey("radio_package")
        val ONBOARDING_COMPLETED  = booleanPreferencesKey("onboarding_completed")
        val SHOW_VITALS           = booleanPreferencesKey("show_vitals")
        val SHOW_TRIP_TRACKER     = booleanPreferencesKey("show_trip_tracker")
        val COMPASS_OFFSET        = floatPreferencesKey("compass_offset")
        val LAST_BEARING          = floatPreferencesKey("last_bearing")
        val LAST_LATITUDE         = doublePreferencesKey("last_latitude")
        val LAST_LONGITUDE        = doublePreferencesKey("last_longitude")
        val SHOW_SOUNDBOARD       = booleanPreferencesKey("show_soundboard")
        val SOUNDBOARD_PADS_JSON  = stringPreferencesKey("soundboard_pads_json")
        val VITALS_AS_BARS        = booleanPreferencesKey("vitals_as_bars")
        val SPEEDOMETER_DIGITAL_ONLY = booleanPreferencesKey("speedometer_digital_only")
        val GRADIENT_DIRECTION    = stringPreferencesKey("gradient_direction")
        val USE_CUSTOM_BG_COLOR   = booleanPreferencesKey("use_custom_bg_color")
        val OBD_ENABLED           = booleanPreferencesKey("obd_enabled")
        val OBD_DEVICE_MAC        = stringPreferencesKey("obd_device_mac")
        val OBD_DEVICE_NAME       = stringPreferencesKey("obd_device_name")
        val FUEL_TYPE             = stringPreferencesKey("fuel_type")
        val SHOW_MAP              = booleanPreferencesKey("show_map")
        val PMTILES_URL           = stringPreferencesKey("pmtiles_url")
        val MAP_RADIUS_KM         = intPreferencesKey("map_radius_km")
        val TILE_URL_TEMPLATE     = stringPreferencesKey("tile_url_template")
        val ROAD_SNAP_METRES      = intPreferencesKey("road_snap_metres")
        val OFFLINE_MAP_MAX_ZOOM  = intPreferencesKey("offline_map_max_zoom")
        val MAP_SHOW_PLACES       = booleanPreferencesKey("map_show_places")
        val SEARCH_ROUTING_ENABLED = booleanPreferencesKey("search_routing_enabled")
        val SHOW_VEHICLE          = booleanPreferencesKey("show_vehicle")
        val SHOW_TEMPERATURE      = booleanPreferencesKey("show_temperature")
        val SHOW_FUEL             = booleanPreferencesKey("show_fuel")
        val FUEL_TANK_LITRES      = intPreferencesKey("fuel_tank_litres")
        val LAST_AMBIENT_TEMP     = floatPreferencesKey("last_ambient_temp")
        val LAST_AMBIENT_TEMP_AT  = longPreferencesKey("last_ambient_temp_at")
        val MAP_DEFAULT_ZOOM      = intPreferencesKey("map_default_zoom")
        val SPEEDOMETER_SHOW_TACHO = booleanPreferencesKey("speedometer_show_tacho")
        val SPEEDOMETER_SHOW_GEAR = booleanPreferencesKey("speedometer_show_gear")
        val BACKGROUND_WATCHERS_ENABLED = booleanPreferencesKey("background_watchers_enabled")
    }

    val settingsFlow: Flow<AppSettings> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs -> readSettings(prefs) }

    private fun readSettings(prefs: Preferences): AppSettings {
            val defaults = AppSettings()
            val shortcutsJson = prefs[Keys.SHORTCUTS_JSON]
            val shortcuts = if (shortcutsJson != null) {
                runCatching {
                    gson.fromJson<List<ShortcutConfig>>(
                        shortcutsJson,
                        object : TypeToken<List<ShortcutConfig>>() {}.type
                    )
                }.getOrNull() ?: defaults.shortcuts
            } else defaults.shortcuts

            val recentDestinations = prefs[Keys.RECENT_DESTINATIONS_JSON]?.let {
                runCatching {
                    gson.fromJson<List<com.openlauncher.app.util.SavedPlace>>(
                        it,
                        object : TypeToken<List<com.openlauncher.app.util.SavedPlace>>() {}.type
                    )
                }.getOrNull()
            } ?: defaults.recentDestinations

            val widgetJson = prefs[Keys.WIDGET_LAYOUT_JSON]
            val widgets = if (widgetJson != null) {
                val loaded = runCatching {
                    gson.fromJson<List<WidgetConfig>>(
                        widgetJson,
                        object : TypeToken<List<WidgetConfig>>() {}.type
                    )
                }.getOrNull() ?: defaults.widgetLayout
                // A layout saved against the old 3-column grid never reaches past
                // column 3, and carried onto the 8-column one it would huddle in
                // the top-left corner of a mostly empty screen. Treat that as a
                // legacy layout and start from the current default instead.
                if (loaded.none { it.gridX + it.spanX > 3 }) defaults.widgetLayout else loaded
            } else defaults.widgetLayout

            return AppSettings(
                vehicleName    = prefs[Keys.VEHICLE_NAME]     ?: defaults.vehicleName,
                accentColor    = prefs[Keys.ACCENT_COLOR]     ?: defaults.accentColor,
                backgroundColor = prefs[Keys.BG_COLOR]        ?: defaults.backgroundColor,
                fontColor      = prefs[Keys.FONT_COLOR]       ?: defaults.fontColor,
                wallpaperUri   = prefs[Keys.WALLPAPER_URI]    ?: defaults.wallpaperUri,
                fontBold       = prefs[Keys.FONT_BOLD]        ?: defaults.fontBold,
                textScale      = prefs[Keys.TEXT_SCALE]       ?: defaults.textScale,
                uiScale        = prefs[Keys.UI_SCALE]         ?: defaults.uiScale,
                clockStyle     = prefs[Keys.CLOCK_STYLE]?.let { runCatching { ClockStyle.valueOf(it) }.getOrNull() } ?: defaults.clockStyle,
                unitSystem     = prefs[Keys.UNIT_SYSTEM]?.let { runCatching { UnitSystem.valueOf(it) }.getOrNull() } ?: defaults.unitSystem,
                appFont        = prefs[Keys.APP_FONT]?.let { runCatching { AppFont.valueOf(it) }.getOrNull() } ?: defaults.appFont,
                showWeather    = prefs[Keys.SHOW_WEATHER]     ?: defaults.showWeather,
                showClock      = prefs[Keys.SHOW_CLOCK]       ?: defaults.showClock,
                showTelemetry  = prefs[Keys.SHOW_TELEMETRY]   ?: defaults.showTelemetry,
                showNowPlaying = prefs[Keys.SHOW_NOW_PLAYING] ?: defaults.showNowPlaying,
                showAltimeter   = prefs[Keys.SHOW_ALTIMETER]   ?: defaults.showAltimeter,
                showSpeedometer = prefs[Keys.SHOW_SPEEDOMETER] ?: defaults.showSpeedometer,
                shortcuts      = shortcuts,
                recentDestinations = recentDestinations,
                widgetLayout   = widgets,
                carPlayPackage      = prefs[Keys.CAR_PLAY_PACKAGE]      ?: defaults.carPlayPackage,
                androidAutoPackage  = prefs[Keys.ANDROID_AUTO_PACKAGE]  ?: defaults.androidAutoPackage,
                useGradient      = prefs[Keys.USE_GRADIENT]        ?: defaults.useGradient,
                gradientEndColor = prefs[Keys.GRADIENT_END_COLOR]  ?: defaults.gradientEndColor,
                wallpaperDim     = prefs[Keys.WALLPAPER_DIM]       ?: defaults.wallpaperDim,
                sidebarPosition  = prefs[Keys.SIDEBAR_POSITION]?.let { runCatching { SidebarPosition.valueOf(it) }.getOrNull() }
                                   ?: if (prefs[Keys.RIGHT_HAND_DRIVE] == true) SidebarPosition.RIGHT else defaults.sidebarPosition,
                bottomBarShortcutsRight = prefs[Keys.BOTTOM_BAR_SHORTCUTS_RIGHT] ?: defaults.bottomBarShortcutsRight,
                dayNightMode     = prefs[Keys.DAY_NIGHT_MODE]?.let { runCatching { DayNightMode.valueOf(it) }.getOrNull() } ?: defaults.dayNightMode,
                showPip          = prefs[Keys.SHOW_PIP]         ?: defaults.showPip,
                pipAppPackage    = prefs[Keys.PIP_APP_PACKAGE]  ?: defaults.pipAppPackage,
                radioPackage     = prefs[Keys.RADIO_PACKAGE]    ?: defaults.radioPackage,
                onboardingCompleted = prefs[Keys.ONBOARDING_COMPLETED] ?: defaults.onboardingCompleted,
                showVitals       = prefs[Keys.SHOW_VITALS]      ?: defaults.showVitals,
                showTripTracker  = prefs[Keys.SHOW_TRIP_TRACKER] ?: defaults.showTripTracker,
                compassOffset    = prefs[Keys.COMPASS_OFFSET]    ?: defaults.compassOffset,
                lastBearing      = prefs[Keys.LAST_BEARING]      ?: defaults.lastBearing,
                lastLatitude     = prefs[Keys.LAST_LATITUDE]     ?: defaults.lastLatitude,
                lastLongitude    = prefs[Keys.LAST_LONGITUDE]    ?: defaults.lastLongitude,
                showSoundboard   = prefs[Keys.SHOW_SOUNDBOARD]   ?: defaults.showSoundboard,
                soundboardPads   = prefs[Keys.SOUNDBOARD_PADS_JSON]?.let {
                    runCatching {
                        gson.fromJson<List<SoundPadConfig>>(it, object : com.google.gson.reflect.TypeToken<List<SoundPadConfig>>() {}.type)
                    }.getOrNull()
                } ?: defaults.soundboardPads,
                vitalsAsBars     = prefs[Keys.VITALS_AS_BARS] ?: defaults.vitalsAsBars,
                speedometerDigitalOnly = prefs[Keys.SPEEDOMETER_DIGITAL_ONLY] ?: defaults.speedometerDigitalOnly,
                gradientDirection = prefs[Keys.GRADIENT_DIRECTION]?.let { runCatching { GradientDirection.valueOf(it) }.getOrNull() } ?: defaults.gradientDirection,
                useCustomBackgroundColor = prefs[Keys.USE_CUSTOM_BG_COLOR] ?: defaults.useCustomBackgroundColor,
                obdEnabled       = prefs[Keys.OBD_ENABLED]     ?: defaults.obdEnabled,
                obdDeviceMac     = prefs[Keys.OBD_DEVICE_MAC]  ?: defaults.obdDeviceMac,
                obdDeviceName    = prefs[Keys.OBD_DEVICE_NAME] ?: defaults.obdDeviceName,
                fuelType         = prefs[Keys.FUEL_TYPE]?.let { runCatching { FuelType.valueOf(it) }.getOrNull() } ?: defaults.fuelType,
                showMap          = prefs[Keys.SHOW_MAP] ?: defaults.showMap,
                pmtilesUrl       = prefs[Keys.PMTILES_URL] ?: defaults.pmtilesUrl,
                offlineMapRadiusKm = prefs[Keys.MAP_RADIUS_KM] ?: defaults.offlineMapRadiusKm,
                tileUrlTemplate  = prefs[Keys.TILE_URL_TEMPLATE] ?: defaults.tileUrlTemplate,
                roadSnapMetres   = prefs[Keys.ROAD_SNAP_METRES] ?: defaults.roadSnapMetres,
                offlineMapMaxZoom = prefs[Keys.OFFLINE_MAP_MAX_ZOOM]
                    ?: defaults.offlineMapMaxZoom,
                mapShowPlaces    = prefs[Keys.MAP_SHOW_PLACES] ?: defaults.mapShowPlaces,
                searchRoutingEnabled = prefs[Keys.SEARCH_ROUTING_ENABLED] ?: defaults.searchRoutingEnabled,
                showVehicle      = prefs[Keys.SHOW_VEHICLE] ?: defaults.showVehicle,
                showTemperature  = prefs[Keys.SHOW_TEMPERATURE] ?: defaults.showTemperature,
                showFuel         = prefs[Keys.SHOW_FUEL] ?: defaults.showFuel,
                fuelTankLitres   = prefs[Keys.FUEL_TANK_LITRES] ?: defaults.fuelTankLitres,
                lastAmbientTempC = prefs[Keys.LAST_AMBIENT_TEMP] ?: defaults.lastAmbientTempC,
                lastAmbientTempAtMs = prefs[Keys.LAST_AMBIENT_TEMP_AT]
                    ?: defaults.lastAmbientTempAtMs,
                mapDefaultZoom   = prefs[Keys.MAP_DEFAULT_ZOOM] ?: defaults.mapDefaultZoom,
                speedometerShowTacho = prefs[Keys.SPEEDOMETER_SHOW_TACHO]
                    ?: defaults.speedometerShowTacho,
                speedometerShowGear = prefs[Keys.SPEEDOMETER_SHOW_GEAR]
                    ?: defaults.speedometerShowGear,
                backgroundWatchersEnabled = prefs[Keys.BACKGROUND_WATCHERS_ENABLED]
                    ?: defaults.backgroundWatchersEnabled
            )
    }

    suspend fun saveSettings(s: AppSettings) {
        context.dataStore.edit { prefs -> writeSettings(prefs, s) }
    }

    /**
     * Atomic read-modify-write. DataStore serializes edit blocks, so concurrent
     * updates can't overwrite each other (unlike transforming a stale snapshot).
     */
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs -> writeSettings(prefs, transform(readSettings(prefs))) }
    }

    private fun writeSettings(prefs: MutablePreferences, s: AppSettings) {
            prefs[Keys.VEHICLE_NAME]       = s.vehicleName
            prefs[Keys.ACCENT_COLOR]       = s.accentColor
            prefs[Keys.BG_COLOR]           = s.backgroundColor
            prefs[Keys.FONT_COLOR]         = s.fontColor
            prefs[Keys.WALLPAPER_URI]      = s.wallpaperUri
            prefs[Keys.FONT_BOLD]          = s.fontBold
            prefs[Keys.TEXT_SCALE]         = s.textScale
            prefs[Keys.UI_SCALE]           = s.uiScale
            prefs[Keys.CLOCK_STYLE]        = s.clockStyle.name
            prefs[Keys.UNIT_SYSTEM]        = s.unitSystem.name
            prefs[Keys.APP_FONT]           = s.appFont.name
            prefs[Keys.SHOW_WEATHER]       = s.showWeather
            prefs[Keys.SHOW_CLOCK]         = s.showClock
            prefs[Keys.SHOW_TELEMETRY]     = s.showTelemetry
            prefs[Keys.SHOW_NOW_PLAYING]   = s.showNowPlaying
            prefs[Keys.SHOW_ALTIMETER]     = s.showAltimeter
            prefs[Keys.SHOW_SPEEDOMETER]   = s.showSpeedometer
            prefs[Keys.SHORTCUTS_JSON]     = gson.toJson(s.shortcuts)
            prefs[Keys.RECENT_DESTINATIONS_JSON] = gson.toJson(s.recentDestinations)
            prefs[Keys.WIDGET_LAYOUT_JSON] = gson.toJson(s.widgetLayout)
            prefs[Keys.CAR_PLAY_PACKAGE]      = s.carPlayPackage
            prefs[Keys.ANDROID_AUTO_PACKAGE]  = s.androidAutoPackage
            prefs[Keys.USE_GRADIENT]       = s.useGradient
            prefs[Keys.GRADIENT_END_COLOR] = s.gradientEndColor
            prefs[Keys.WALLPAPER_DIM]      = s.wallpaperDim
            prefs[Keys.SIDEBAR_POSITION]           = s.sidebarPosition.name
            prefs[Keys.BOTTOM_BAR_SHORTCUTS_RIGHT] = s.bottomBarShortcutsRight
            prefs[Keys.DAY_NIGHT_MODE]     = s.dayNightMode.name
            prefs[Keys.SHOW_PIP]           = s.showPip
            prefs[Keys.PIP_APP_PACKAGE]    = s.pipAppPackage
            prefs[Keys.RADIO_PACKAGE]      = s.radioPackage
            prefs[Keys.ONBOARDING_COMPLETED] = s.onboardingCompleted
            prefs[Keys.SHOW_VITALS]        = s.showVitals
            prefs[Keys.SHOW_TRIP_TRACKER]  = s.showTripTracker
            prefs[Keys.COMPASS_OFFSET]     = s.compassOffset
            prefs[Keys.LAST_BEARING]       = s.lastBearing
            prefs[Keys.LAST_LATITUDE]      = s.lastLatitude
            prefs[Keys.LAST_LONGITUDE]     = s.lastLongitude
            prefs[Keys.SHOW_SOUNDBOARD]    = s.showSoundboard
            prefs[Keys.SOUNDBOARD_PADS_JSON] = gson.toJson(s.soundboardPads)
            prefs[Keys.VITALS_AS_BARS]     = s.vitalsAsBars
            prefs[Keys.SPEEDOMETER_DIGITAL_ONLY] = s.speedometerDigitalOnly
            prefs[Keys.GRADIENT_DIRECTION] = s.gradientDirection.name
            prefs[Keys.USE_CUSTOM_BG_COLOR] = s.useCustomBackgroundColor
            prefs[Keys.OBD_ENABLED]        = s.obdEnabled
            prefs[Keys.OBD_DEVICE_MAC]     = s.obdDeviceMac
            prefs[Keys.OBD_DEVICE_NAME]    = s.obdDeviceName
            prefs[Keys.FUEL_TYPE]          = s.fuelType.name
            prefs[Keys.SHOW_MAP]            = s.showMap
            prefs[Keys.PMTILES_URL]         = s.pmtilesUrl
            prefs[Keys.MAP_RADIUS_KM]       = s.offlineMapRadiusKm
            prefs[Keys.TILE_URL_TEMPLATE]   = s.tileUrlTemplate
            prefs[Keys.ROAD_SNAP_METRES]    = s.roadSnapMetres
            prefs[Keys.OFFLINE_MAP_MAX_ZOOM] = s.offlineMapMaxZoom
            prefs[Keys.MAP_SHOW_PLACES]     = s.mapShowPlaces
            prefs[Keys.SEARCH_ROUTING_ENABLED] = s.searchRoutingEnabled
            prefs[Keys.SHOW_VEHICLE]        = s.showVehicle
            prefs[Keys.SHOW_TEMPERATURE]    = s.showTemperature
            prefs[Keys.SHOW_FUEL]           = s.showFuel
            prefs[Keys.FUEL_TANK_LITRES]    = s.fuelTankLitres
            prefs[Keys.LAST_AMBIENT_TEMP]   = s.lastAmbientTempC
            prefs[Keys.LAST_AMBIENT_TEMP_AT] = s.lastAmbientTempAtMs
            prefs[Keys.MAP_DEFAULT_ZOOM]    = s.mapDefaultZoom
            prefs[Keys.SPEEDOMETER_SHOW_TACHO] = s.speedometerShowTacho
            prefs[Keys.SPEEDOMETER_SHOW_GEAR] = s.speedometerShowGear
            prefs[Keys.BACKGROUND_WATCHERS_ENABLED] = s.backgroundWatchersEnabled
    }

    suspend fun resetToDefaults() {
        context.dataStore.edit { it.clear() }
    }
}
