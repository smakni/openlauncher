package com.openlauncher.app.viewmodel

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.openlauncher.app.R
import com.openlauncher.app.data.AppSettings
import com.openlauncher.app.data.DayNightMode
import com.openlauncher.app.data.DefaultShortcutIcon
import com.openlauncher.app.data.SettingsRepository
import com.openlauncher.app.data.ShortcutConfig
import com.openlauncher.app.data.SoundPadConfig
import com.openlauncher.app.data.WeatherApi
import com.openlauncher.app.data.defaultShortcuts
import com.openlauncher.app.util.SunriseSunset
import com.openlauncher.app.model.AppInfo
import com.openlauncher.app.model.NavDestination
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.model.WeatherState
import com.openlauncher.app.service.MediaListenerService
import com.openlauncher.app.util.LocationCompassManager
import com.openlauncher.app.util.LocationData
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** Smallest heading change worth writing to storage, in degrees. */
private const val BEARING_SAVE_DELTA = 10f

/** Roughly a hundred metres, past which the remembered position is worth updating. */
private const val POSITION_SAVE_DEGREES = 0.001

/**
 * Settings, navigation, layout, apps, media, weather, location and map.
 *
 * The car lives in [VehicleViewModel] (head unit modules through SyuBridge, and
 * the OBD dongle); the radio widget's backends in [HardwareRadioController]; the
 * widget-grid edits in [WidgetLayoutEditor].
 */
class LauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepo = SettingsRepository(application)
    private val locationMgr  = LocationCompassManager(application)

    // ── Offline map ───────────────────────────────────────────────────────────
    // Lazy: building this eagerly touched MapLibre before it was initialised
    // and crashed the launcher at startup.
    private val mapDownloader by lazy {
        com.openlauncher.app.util.TileDownloader(getApplication())
    }

    /** The template downloaded tiles are served through, when any exist. */
    private fun localTileTemplate(): String =
        if (mapDownloader.hasTiles(getApplication())) {
            mapDownloader.localTemplate(getApplication())
        } else ""
    val mapDownload: StateFlow<com.openlauncher.app.util.DownloadState> = mapDownloader.state

    /**
     * Style URI with its tile source resolved. Rewritten on each call because an
     * archive can be imported, or the remote build changed, between calls.
     */
    fun mapStyleUri(dayMode: Boolean = false): String = runCatching {
        com.openlauncher.app.util.OfflineMapStore.resolvedStyleUri(
            getApplication(),
            settings.value.pmtilesUrl,
            settings.value.tileUrlTemplate,
            showPlaces = settings.value.mapShowPlaces,
            localTileTemplate = localTileTemplate(),
            dayMode = dayMode
        )
    }.getOrDefault("")

    fun hasMapData(): Boolean = runCatching {
        com.openlauncher.app.util.OfflineMapStore.hasAnySource(
            getApplication(), settings.value.pmtilesUrl, settings.value.tileUrlTemplate
        )
    }.getOrDefault(false)

    /** Downloads the area around the last fix; without one there is no centre. */
    fun downloadMapAroundMe() {
        val fix = locationMgr.location.value ?: return
        mapDownloader.download(
            scope     = viewModelScope,
            template  = settings.value.tileUrlTemplate,
            centreLat = fix.latitude,
            centreLon = fix.longitude,
            radiusKm  = settings.value.offlineMapRadiusKm.toDouble(),
            maxZoom   = settings.value.offlineMapMaxZoom
        )
    }

    fun clearDownloadedMaps() = mapDownloader.clear()

    fun cancelMapDownload() = mapDownloader.cancel()

    // ── Settings ──────────────────────────────────────────────────────────────
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .onEach { _settingsLoaded.value = true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    fun updateSettings(block: AppSettings.() -> AppSettings) {
        viewModelScope.launch { settingsRepo.updateSettings { it.block() } }
    }

    fun resetSettings() {
        viewModelScope.launch { settingsRepo.resetToDefaults() }
    }

    // ── Navigation ────────────────────────────────────────────────────────────
    private val _nav = MutableStateFlow(NavDestination.HOME)
    val nav: StateFlow<NavDestination> = _nav

    fun navigate(dest: NavDestination) { _nav.value = dest }

    // ── Shortcut picker ───────────────────────────────────────────────────────
    private val _shortcutPickerSlot = MutableStateFlow<Int?>(null)
    val shortcutPickerSlot: StateFlow<Int?> = _shortcutPickerSlot

    fun startShortcutPicker(slot: Int) {
        _shortcutPickerSlot.value = slot
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun assignShortcut(slot: Int, app: AppInfo) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                while (list.size <= slot) list.add(ShortcutConfig())
                list[slot] = ShortcutConfig(packageName = app.packageName, label = app.appName)
            })
        }
        _shortcutPickerSlot.value = null
        _nav.value = NavDestination.HOME
    }

    fun removeShortcut(slot: Int) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                if (slot in list.indices) {
                    list[slot] = defaultShortcuts().getOrNull(slot) ?: ShortcutConfig()
                }
            })
        }
    }

    fun reorderShortcut(from: Int, to: Int) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                val item = list.removeAt(from)
                list.add(to.coerceIn(0, list.size), item)
            })
        }
    }

    fun setShortcutIcon(slot: Int, icon: DefaultShortcutIcon?) {
        updateSettings {
            copy(shortcuts = shortcuts.toMutableList().also { list ->
                if (slot in list.indices) list[slot] = list[slot].copy(customIconOverride = icon)
            })
        }
    }

    fun cancelShortcutPicker() {
        _shortcutPickerSlot.value = null
    }

    // ── CarPlay / Android Auto picker ─────────────────────────────────────────
    enum class AppPickerTarget { CARPLAY, ANDROID_AUTO, PIP, RADIO }

    private val _appPickerTarget = MutableStateFlow<AppPickerTarget?>(null)
    val carPlayPickerActive: StateFlow<Boolean> = MutableStateFlow(false) // kept for compat
    val appPickerTarget: StateFlow<AppPickerTarget?> = _appPickerTarget

    fun startCarPlayPicker() {
        _appPickerTarget.value = AppPickerTarget.CARPLAY
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startAndroidAutoPicker() {
        _appPickerTarget.value = AppPickerTarget.ANDROID_AUTO
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startPipPicker() {
        _appPickerTarget.value = AppPickerTarget.PIP
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun startRadioPicker() {
        _appPickerTarget.value = AppPickerTarget.RADIO
        _nav.value = NavDestination.APP_LIBRARY
    }

    fun assignPickerApp(app: AppInfo) {
        when (_appPickerTarget.value) {
            AppPickerTarget.CARPLAY      -> updateSettings { copy(carPlayPackage = app.packageName) }
            AppPickerTarget.ANDROID_AUTO -> updateSettings { copy(androidAutoPackage = app.packageName) }
            AppPickerTarget.PIP          -> updateSettings { copy(pipAppPackage = app.packageName) }
            AppPickerTarget.RADIO        -> updateSettings { copy(radioPackage = app.packageName) }
            null -> {}
        }
        _appPickerTarget.value = null
        _nav.value = NavDestination.HOME
    }

    fun clearCarPlayApp()      { updateSettings { copy(carPlayPackage = "") } }
    fun clearAndroidAutoApp()  { updateSettings { copy(androidAutoPackage = "") } }
    fun clearPipApp()          { updateSettings { copy(pipAppPackage = "") } }
    fun clearRadioApp()        { updateSettings { copy(radioPackage = "") } }

    fun updateWidgetConfig(id: String, spanX: Int, spanY: Int) =
        updateSettings { WidgetLayoutEditor.updateWidgetConfig(this, id, spanX, spanY) }

    fun moveWidgetConfig(id: String, gridX: Int, gridY: Int) =
        updateSettings { WidgetLayoutEditor.moveWidgetConfig(this, id, gridX, gridY) }

    fun addWidget(id: String) = updateSettings { WidgetLayoutEditor.addWidget(this, id) }

    fun removeWidget(id: String) = updateSettings { WidgetLayoutEditor.removeWidget(this, id) }

    fun updateSoundboardPad(index: Int, pad: SoundPadConfig) =
        updateSettings { WidgetLayoutEditor.updateSoundboardPad(this, index, pad) }

    fun cancelCarPlayPicker() {
        _appPickerTarget.value = null
    }

    // ── Rearrange mode ────────────────────────────────────────────────────────
    private val _rearrangeMode = MutableStateFlow(false)
    val rearrangeMode: StateFlow<Boolean> = _rearrangeMode

    fun toggleRearrangeMode() { _rearrangeMode.value = !_rearrangeMode.value }
    fun exitRearrangeMode()   { _rearrangeMode.value = false }

    // ── Installed apps ────────────────────────────────────────────────────────
    private val _apps = MutableStateFlow<List<AppInfo>>(emptyList())
    val apps: StateFlow<List<AppInfo>> = _apps

    private val _appsLoading = MutableStateFlow(false)
    val appsLoading: StateFlow<Boolean> = _appsLoading

    fun loadInstalledApps() {
        if (_appsLoading.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _appsLoading.value = true
            val pm = getApplication<Application>().packageManager

            // Use getInstalledApplications — same source Android Settings uses,
            // catches apps with no launcher/ACTION_MAIN activity (e.g. CarPlay companions)
            _apps.value = pm.getInstalledApplications(0)
                .mapNotNull { appInfo ->
                    try {
                        val label = pm.getApplicationLabel(appInfo).toString()
                        if (label.isBlank()) return@mapNotNull null
                        AppInfo(
                            packageName = appInfo.packageName,
                            appName     = label,
                            icon        = pm.getApplicationIcon(appInfo),
                            isSystemApp = (appInfo.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0
                        )
                    } catch (_: Exception) { null }
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName }
            _appsLoading.value = false
        }
    }

    fun launchApp(packageName: String) {
        val app = getApplication<Application>()
        val pm  = app.packageManager
        // Try standard launch intent first; fall back to first ACTION_MAIN activity in package
        val intent = pm.getLaunchIntentForPackage(packageName)
            ?: pm.queryIntentActivities(
                Intent(Intent.ACTION_MAIN).setPackage(packageName), 0
            ).firstOrNull()?.activityInfo?.let { ai ->
                Intent(Intent.ACTION_MAIN).apply {
                    setClassName(ai.packageName, ai.name)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
        // Without options the system applies its own default, which on these ROMs
        // is usually an abrupt cut. Supplying the pair explicitly makes the
        // launcher hand over to the app rather than disappear behind it.
        val options = runCatching {
            android.app.ActivityOptions
                .makeCustomAnimation(app, R.anim.app_open_enter, R.anim.app_open_exit)
                .toBundle()
        }.getOrNull()

        intent?.let { app.startActivity(it, options) }
    }

    // ── Now Playing ───────────────────────────────────────────────────────────
    val nowPlaying: StateFlow<NowPlayingState?> = MediaListenerService.nowPlaying
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun playPause() { nowPlaying.value?.controller?.also { ctrl ->
        val state = ctrl.playbackState?.state
        if (state == android.media.session.PlaybackState.STATE_PLAYING)
            ctrl.transportControls?.pause()
        else
            ctrl.transportControls?.play()
    }}

    fun skipNext() { nowPlaying.value?.controller?.transportControls?.skipToNext() }
    fun skipPrev() { nowPlaying.value?.controller?.transportControls?.skipToPrevious() }

    // ── Weather ───────────────────────────────────────────────────────────────
    private val _weather = MutableStateFlow<WeatherState?>(null)
    val weather: StateFlow<WeatherState?> = _weather

    private val _weatherError = MutableStateFlow<String?>(null)
    val weatherError: StateFlow<String?> = _weatherError

    private var weatherJob: Job? = null

    fun fetchWeather(lat: Double, lon: Double, metric: Boolean) {
        weatherJob?.cancel()
        weatherJob = viewModelScope.launch {
            try {
                // Always request celsius — the state stores celsius and the widget
                // converts for display, so requesting fahrenheit just round-tripped
                // the value through two lossy conversions
                val resp = WeatherApi.service.getForecast(lat, lon, temperatureUnit = "celsius")
                resp.currentWeather?.let { cw ->
                    _weather.value = WeatherState(
                        temperatureCelsius = cw.temperature,
                        weatherCode       = cw.weathercode,
                        windspeedKmh      = cw.windspeed,
                        isDay             = cw.isDay == 1
                    )
                }
                _weatherError.value = null
            } catch (e: Exception) {
                _weatherError.value = e.message
            }
        }
    }

    // ── Location & Compass ────────────────────────────────────────────────────
    val location: StateFlow<LocationData?> = locationMgr.location
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val compassBearing: StateFlow<Float> = locationMgr.bearing
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0f)

    // Re-evaluated every minute: a parked car produces no location updates
    // (minDistance filters), so AUTO mode must also flip on time alone.
    private val minuteTicker = flow { while (true) { emit(Unit); delay(60_000L) } }

    val isDayMode: StateFlow<Boolean> = combine(settings, locationMgr.location, minuteTicker) { s, loc, _ ->
        when (s.dayNightMode) {
            DayNightMode.DARK   -> false
            DayNightMode.LIGHT  -> true
            // Falling back to the clock rather than to a fixed value: without a fix
            // this used to pin the theme to dark and never switch again, which is
            // the one thing the mode exists to avoid.
            DayNightMode.AUTO   -> loc?.let { SunriseSunset.isDay(it.latitude, it.longitude) }
                ?: SunriseSunset.isDayByClock()
            DayNightMode.SYSTEM -> false // placeholder — overridden in MainActivity via isSystemInDarkTheme()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun startLocationUpdates() {
        locationMgr.restoreBearing(settings.value.lastBearing)
        locationMgr.start()
    }
    fun stopLocationUpdates()  = locationMgr.stop()

    // ── Connectivity ──────────────────────────────────────────────────────────
    private val _isWifi = MutableStateFlow(false)
    private val _isData = MutableStateFlow(false)
    val isWifi: StateFlow<Boolean> = _isWifi
    val isData: StateFlow<Boolean> = _isData

    fun refreshMedia() {
        MediaListenerService.requestRefresh()
    }

    // ── Radio ─────────────────────────────────────────────────────────────────
    private val radioCtl = HardwareRadioController(getApplication(), viewModelScope, settings, nowPlaying)

    val hardwareRadio: StateFlow<HardwareRadioState?> = radioCtl.hardwareRadio

    fun radioTune(band: String, freqMhz: Float) = radioCtl.radioTune(band, freqMhz)
    fun radioSeekUp() = radioCtl.radioSeekUp()
    fun radioSeekDown() = radioCtl.radioSeekDown()
    fun radioCycleFm() = radioCtl.radioCycleFm()
    fun radioSwitchAm() = radioCtl.radioSwitchAm()
    fun stopHardwareRadioApp() = radioCtl.stopHardwareRadioApp()
    fun launchHardwareRadioApp() = radioCtl.launchHardwareRadioApp()

    fun refreshConnectivity() {
        val cm = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            _isWifi.value = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
            _isData.value = caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        } else {
            // activeNetwork requires API 23 — legacy path for Android 5.x head units
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            val connected = info?.isConnected == true
            @Suppress("DEPRECATION")
            val type = info?.type
            _isWifi.value = connected && type == ConnectivityManager.TYPE_WIFI
            _isData.value = connected && type == ConnectivityManager.TYPE_MOBILE
        }
    }

    override fun onCleared() {
        super.onCleared()
        locationMgr.stop()
        radioCtl.stop()
    }

    init {
        loadInstalledApps()
        refreshConnectivity()
        radioCtl.start()

        // Persist the heading, but sparingly: fixes arrive every second and
        // writing each one would hammer the store for a value only read at
        // startup. A ten degree move is the smallest worth remembering.
        viewModelScope.launch {
            var saved = 0f
            locationMgr.bearing.collect { current ->
                val delta = kotlin.math.abs(((current - saved + 540f) % 360f) - 180f)
                if (delta >= BEARING_SAVE_DELTA) {
                    saved = current
                    settingsRepo.updateSettings { it.copy(lastBearing = current) }
                }
            }
        }

        // Remembered so the map can open where the car was left. A hundred metres
        // is far enough to be worth a write and rare enough not to churn the
        // store at the rate fixes arrive.
        viewModelScope.launch {
            var savedLat = 0.0
            var savedLon = 0.0
            locationMgr.location.collect { fix ->
                fix ?: return@collect
                val moved = kotlin.math.abs(fix.latitude - savedLat) > POSITION_SAVE_DEGREES ||
                    kotlin.math.abs(fix.longitude - savedLon) > POSITION_SAVE_DEGREES
                if (moved) {
                    savedLat = fix.latitude
                    savedLon = fix.longitude
                    settingsRepo.updateSettings {
                        it.copy(lastLatitude = fix.latitude, lastLongitude = fix.longitude)
                    }
                }
            }
        }

        // Fetch weather on first location fix, then every 30 minutes.
        // The minute ticker covers the parked case where no location updates arrive.
        viewModelScope.launch {
            var lastFetchMs = 0L
            merge(
                locationMgr.location.filterNotNull(),
                minuteTicker.mapNotNull { locationMgr.location.value }
            ).collect { loc ->
                val now = System.currentTimeMillis()
                if (now - lastFetchMs >= 30 * 60 * 1_000L) {
                    lastFetchMs = now
                    fetchWeather(loc.latitude, loc.longitude, settings.value.unitSystem.name == "METRIC")
                }
            }
        }
    }
}
