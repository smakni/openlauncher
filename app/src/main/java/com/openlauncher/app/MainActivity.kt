package com.openlauncher.app

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.animation.*
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.openlauncher.app.data.DayNightMode
import com.openlauncher.app.data.SidebarPosition
import com.openlauncher.app.data.GradientDirection
import com.openlauncher.app.data.DefaultShortcutIcon
import com.openlauncher.app.model.NavDestination
import com.openlauncher.app.model.NowPlayingState
import com.openlauncher.app.syu.FinalMain
import com.openlauncher.app.syu.FinalSound
import com.openlauncher.app.ui.phone.CallOverlay
import com.openlauncher.app.ui.phone.PhoneScreen
import com.openlauncher.app.ui.phone.Projection
import com.openlauncher.app.ui.phone.ProjectionCallBar
import com.openlauncher.app.ui.components.Sidebar
import com.openlauncher.app.ui.screen.*
import com.openlauncher.app.ui.theme.OpenLauncherTheme
import com.openlauncher.app.ui.theme.accentFor
import com.openlauncher.app.viewmodel.LauncherViewModel
import com.openlauncher.app.viewmodel.VehicleViewModel

class MainActivity : ComponentActivity() {

    private val vm: LauncherViewModel by viewModels()
    private val vehicleVm: VehicleViewModel by viewModels()

    private val locationPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { granted ->
        if (granted[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            granted[Manifest.permission.ACCESS_COARSE_LOCATION] == true) {
            vm.startLocationUpdates()
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Installed before anything else, so a fault during startup is still
        // recorded. With no usable ADB on this unit, a crash that leaves no
        // trace costs a build and a drive to guess at.
        com.openlauncher.app.util.CrashLog.install(this)
        super.onCreate(savedInstanceState)
        hideSystemBars()

        setContent {
            val settingsLoaded by vm.settingsLoaded.collectAsStateWithLifecycle()
            val settings       by vm.settings.collectAsStateWithLifecycle()
            val nav            by vm.nav.collectAsStateWithLifecycle()
            val apps        by vm.apps.collectAsStateWithLifecycle()
            val appsLoading by vm.appsLoading.collectAsStateWithLifecycle()
            val nowPlaying  by vm.nowPlaying.collectAsStateWithLifecycle()
            val weather     by vm.weather.collectAsStateWithLifecycle()
            val location    by vm.location.collectAsStateWithLifecycle()
            val obdStatus   by vehicleVm.obdStatus.collectAsStateWithLifecycle()
            val mapDownload by vm.mapDownload.collectAsStateWithLifecycle()
            // Resolving the style writes a file, so it is keyed on the settings
            // that change it rather than run on every recomposition. Both keys
            // matter: keyed on the PMTiles URL alone, switching to a tile
            // template left the old style in place and the source unchanged.
            val hasMapData = remember(settings.pmtilesUrl, settings.tileUrlTemplate) {
                vm.hasMapData()
            }
            val vehicle     by vehicleVm.vehicle.collectAsStateWithLifecycle()
            val bt          by vehicleVm.bt.collectAsStateWithLifecycle()
            val sound       by vehicleVm.sound.collectAsStateWithLifecycle()
            val mainUnit    by vehicleVm.main.collectAsStateWithLifecycle()
            // Bluetooth music from the head unit's own BT module has no Android
            // media session, so its ID3 tags are shown instead when it is the
            // source (or when nothing else is playing).
            val btMusic = bt.a2dpConnected && !bt.id3Title.isNullOrBlank() &&
                (sound.source == FinalSound.SB_BTAV || mainUnit.appId == FinalMain.APP_ID_BTAV || nowPlaying == null)
            // CarPlay / Android Auto running: calls belong to it, not to the
            // launcher's overlay.
            val livePackages by com.openlauncher.app.service.MediaListenerService.livePackages
                .collectAsStateWithLifecycle()
            val projecting = Projection.active(
                livePackages, settings.carPlayPackage, settings.androidAutoPackage, mainUnit.ecarlinkOn
            )
            val projectionPackage = settings.carPlayPackage.ifBlank { null }
                ?: livePackages.firstOrNull { it in Projection.packages(settings.carPlayPackage, settings.androidAutoPackage) }
            // "Show here" lasts for one call only.
            var showCallAnyway by remember { mutableStateOf(false) }
            LaunchedEffect(bt.inCall) { if (!bt.inCall) showCallAnyway = false }
            val shownNowPlaying = if (btMusic) NowPlayingState(
                title = bt.id3Title.orEmpty(),
                artist = bt.id3Artist.orEmpty(),
                albumArt = null,
                isPlaying = bt.playing,
                controller = null
            ) else nowPlaying
            val bearing     by vm.compassBearing.collectAsStateWithLifecycle()
            val isWifi      by vm.isWifi.collectAsStateWithLifecycle()
            val isData      by vm.isData.collectAsStateWithLifecycle()
            val isDayModeVM by vm.isDayMode.collectAsStateWithLifecycle()
            val hardwareRadio by vm.hardwareRadio.collectAsStateWithLifecycle()
            val systemIsDark = isSystemInDarkTheme()
            val isDayMode = if (settings.dayNightMode == DayNightMode.SYSTEM) !systemIsDark else isDayModeVM
            // Day mode is a key too: the style file carries the palette, so a
            // switch between night and day has to rewrite it. Without that the
            // map stayed black under a light interface.
            val mapStyleUri = remember(settings.pmtilesUrl, settings.tileUrlTemplate, isDayMode) {
                vm.mapStyleUri(isDayMode)
            }
            val pickerSlot      by vm.shortcutPickerSlot.collectAsStateWithLifecycle()
            val appPickerTarget by vm.appPickerTarget.collectAsStateWithLifecycle()

            val bg             = if (settings.useCustomBackgroundColor) {
                Color(settings.backgroundColor)
            } else {
                if (isDayMode) Color(0xFFEEEEEE) else Color.Black
            }
            // Derived from the background rather than used raw: the default accent
            // is white, which is invisible on the light theme, and everything
            // tinted with it went with it.
            val accent         = accentFor(Color(settings.accentColor), bg)
            val textColor      = if (isDayMode) Color(0xFF111111) else Color(settings.fontColor)
            val bgGradientEnd  = Color(settings.gradientEndColor)
            val bgBrush        = if (settings.useCustomBackgroundColor && settings.useGradient) {
                val colors = listOf(bg, bgGradientEnd)
                when (settings.gradientDirection) {
                    GradientDirection.TOP_TO_BOTTOM -> androidx.compose.ui.graphics.Brush.verticalGradient(colors)
                    GradientDirection.LEFT_TO_RIGHT -> androidx.compose.ui.graphics.Brush.horizontalGradient(colors)
                    GradientDirection.DIAGONAL -> androidx.compose.ui.graphics.Brush.linearGradient(colors)
                    GradientDirection.RADIAL -> androidx.compose.ui.graphics.Brush.radialGradient(colors)
                }
            } else null

            val baseDensity = LocalDensity.current
            CompositionLocalProvider(
                LocalDensity provides Density(
                    density   = baseDensity.density * settings.uiScale,
                    fontScale = baseDensity.fontScale
                )
            ) {
                if (!settingsLoaded) {
                    Box(modifier = Modifier.fillMaxSize().background(Color.Black))
                } else OpenLauncherTheme(
                    accent     = accent,
                    background = bg,
                    textColor  = textColor,
                    fontBold   = settings.fontBold,
                    textScale  = settings.textScale,
                    appFont    = settings.appFont,
                    isDayMode  = isDayMode,
                    useCustomBg = settings.useCustomBackgroundColor
                ) {
                if (!settings.onboardingCompleted) {
                    OnboardingScreen(
                        accent = accent,
                        onComplete = {
                            vm.updateSettings { copy(onboardingCompleted = true) }
                            // Start location updates immediately upon completion
                            vm.startLocationUpdates()
                        }
                    )
                } else {
                    Box(modifier = Modifier.fillMaxSize().let { m ->
                        if (bgBrush != null) m.background(bgBrush) else m.background(bg)
                    }) {
                        // Optional wallpaper layer
                        if (settings.wallpaperUri.isNotEmpty()) {
                            AsyncImage(
                                model              = android.net.Uri.parse(settings.wallpaperUri),
                                contentDescription = null,
                                contentScale       = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier           = Modifier.fillMaxSize()
                            )
                            Box(modifier = Modifier.fillMaxSize()
                                .background(Color.Black.copy(alpha = settings.wallpaperDim)))
                        }

                        val isBottomBar    = settings.sidebarPosition == SidebarPosition.BOTTOM
                        val layoutDivColor = if (isDayMode) Color(0xFFCCCCCC) else Color(0xFF1A1A1A)

                        val sidebarContent: @Composable () -> Unit = {
                            // The sidebar used to receive only 35% of the UI scale so it
                            // would not eat horizontal room. On an ultrawide panel it costs
                            // around 7% of the width even at maximum, and damping it left
                            // the bar tiny while everything else grew — which the setting
                            // describes itself as not doing. Its shortcut list scrolls, so
                            // full scale cannot push entries out of reach.
                            val sidebarDensity = Density(
                                density   = baseDensity.density * settings.uiScale,
                                fontScale = baseDensity.fontScale
                            )
                            CompositionLocalProvider(LocalDensity provides sidebarDensity) {
                                Sidebar(
                                    currentDest   = nav,
                                    settings      = settings,
                                    isHorizontal  = isBottomBar,
                                    installedIconFor = { pkg ->
                                        apps.find { it.packageName == pkg }?.icon
                                    },
                                    onNavigate    = { dest ->
                                        vm.cancelShortcutPicker()
                                        vm.cancelCarPlayPicker()
                                        vm.exitRearrangeMode()
                                        vm.navigate(dest)
                                    },
                                    onShortcutClick = { slot ->
                                        val shortcut = settings.shortcuts[slot]
                                        // The launcher is the phone now: the Phone
                                        // shortcut, and one pointing at the vendor's
                                        // BT app, open the Phone screen instead.
                                        val isPhone = shortcut.packageName == VENDOR_BT_PACKAGE ||
                                            (shortcut.packageName.isEmpty() && shortcut.defaultIcon == DefaultShortcutIcon.PHONE)
                                        if (isPhone) {
                                            vm.navigate(NavDestination.PHONE)
                                        } else if (shortcut.packageName.isNotEmpty()) {
                                            vm.launchApp(shortcut.packageName)
                                        }
                                    },
                                    onShortcutLongPress  = { slot -> vm.startShortcutPicker(slot) },
                                    onShortcutRemove     = { slot -> vm.removeShortcut(slot) },
                                    onShortcutSetIcon    = { slot, icon -> vm.setShortcutIcon(slot, icon) },
                                    onReorder            = { from, to -> vm.reorderShortcut(from, to) }
                                )
                            }
                        }

                        val mainPane: @Composable (Modifier) -> Unit = { paneModifier ->
                            // ── Main content pane ─────────────────────────────
                            AnimatedContent(
                                targetState   = nav,
                                // A fade and nothing else. The sideways slide
                                // implied a direction — that one screen sits to
                                // the left of another — which is not true of a
                                // launcher whose panes have no order, and it read
                                // as movement in a vehicle that was already
                                // moving.
                                transitionSpec = { fadeIn() togetherWith fadeOut() },
                                modifier = paneModifier,
                                label    = "pane_transition"
                            ) { destination ->
                                when (destination) {
                                    NavDestination.HOME -> HomeScreen(
                                        mapStyleUri         = mapStyleUri,
                                        hasMapData          = hasMapData,
                                        vehicle             = vehicle,
                                        obdStatus           = obdStatus,
                                        settings            = settings,
                                        weather             = weather,
                                        nowPlaying          = shownNowPlaying,
                                        location            = location,
                                        bearing             = bearing,
                                        isWifi              = isWifi,
                                        isData              = isData,
                                        isDayMode           = isDayMode,
                                        onPlayPause         = { if (btMusic) vehicleVm.phone.musicPlayPause() else vm.playPause() },
                                        onNext              = { if (btMusic) vehicleVm.phone.musicNext() else vm.skipNext() },
                                        onPrev              = { if (btMusic) vehicleVm.phone.musicPrev() else vm.skipPrev() },
                                        onLaunchCarPlay     = { vm.launchApp(settings.carPlayPackage) },
                                        onLaunchAndroidAuto = { vm.launchApp(settings.androidAutoPackage) },
                                        onAssignCarPlay     = { vm.startCarPlayPicker() },
                                        onAssignAndroidAuto = { vm.startAndroidAutoPicker() },
                                        onClearCarPlay      = { vm.clearCarPlayApp() },
                                        onClearAndroidAuto  = { vm.clearAndroidAutoApp() },
                                        onAssignPip         = { vm.startPipPicker() },
                                        onClearPip          = { vm.clearPipApp() },
                                        onLaunchPip         = { vm.launchApp(settings.pipAppPackage) },
                                        onTapNowPlaying     = {
                                            val pkg = nowPlaying?.controller?.packageName
                                            if (!pkg.isNullOrEmpty()) vm.launchApp(pkg)
                                        },
                                        onUpdateWidget      = { id, sx, sy -> vm.updateWidgetConfig(id, sx, sy) },
                                        onMoveWidget        = { id, gx, gy -> vm.moveWidgetConfig(id, gx, gy) },
                                        onAddWidget         = { id -> vm.addWidget(id) },
                                        onRemoveWidget      = { id -> vm.removeWidget(id) },
                                        onSetClockStyle     = { style -> vm.updateSettings { copy(clockStyle = style) } },
                                        onSetVitalsAsBars   = { asBars -> vm.updateSettings { copy(vitalsAsBars = asBars) } },
                                        onSetSpeedometerDigitalOnly = { digital -> vm.updateSettings { copy(speedometerDigitalOnly = digital) } },
                                        onSetSpeedometerShowTacho = { show -> vm.updateSettings { copy(speedometerShowTacho = show) } },
                                        onUpdateSoundPad    = { idx, pad -> vm.updateSoundboardPad(idx, pad) },
                                        hardwareRadio         = hardwareRadio,
                                        onLaunchHardwareRadio = { vm.launchHardwareRadioApp() },
                                        onStopHardwareRadio   = { vm.stopHardwareRadioApp() },
                                        onRadioSeekUp         = { vm.radioSeekUp() },
                                        onRadioSeekDown       = { vm.radioSeekDown() },
                                        onRadioCycleFm        = { vm.radioCycleFm() },
                                        onRadioSwitchAm       = { vm.radioSwitchAm() },
                                        onRadioTune           = { band, freq -> vm.radioTune(band, freq) },
                                        onAssignRadio         = { vm.startRadioPicker() },
                                        phone                 = bt,
                                        onOpenPhone           = { vm.navigate(NavDestination.PHONE) },
                                        onPhoneRedial         = { vehicleVm.phone.redial() }
                                    )

                                    NavDestination.APP_LIBRARY -> AppLibraryScreen(
                                        apps                = apps,
                                        isLoading           = appsLoading,
                                        isPickerMode        = pickerSlot != null,
                                        pickerSlot          = pickerSlot,
                                        isCarPlayPickerMode = appPickerTarget != null,
                                        carPlayPickerLabel  = when (appPickerTarget) {
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.ANDROID_AUTO -> "CHOOSE ANDROID AUTO APP"
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.PIP          -> "CHOOSE PIP APP"
                                            com.openlauncher.app.viewmodel.LauncherViewModel.AppPickerTarget.RADIO        -> "CHOOSE RADIO APP"
                                            else -> "CHOOSE CARPLAY APP"
                                        },
                                        accent              = accent,
                                        onAppClick          = { app -> vm.launchApp(app.packageName) },
                                        onPickerSelect      = { slot, app -> vm.assignShortcut(slot, app) },
                                        onCarPlaySelect     = { app -> vm.assignPickerApp(app) }
                                    )

                                    NavDestination.SETTINGS -> SettingsScreen(
                                        settings  = settings,
                                        accent    = accent,
                                        onUpdate  = { block -> vm.updateSettings(block) },
                                        onReset   = { vm.resetSettings() },
                                        obdStatus = obdStatus,
                                        pairedObdAdapters = { vehicleVm.pairedObdAdapters() },
                                        mapDownload = mapDownload,
                                        onDownloadMap = { vm.downloadMapAroundMe() },
                                        onClearMaps = { vm.clearDownloadedMaps() },
                                        onOpenDiagnostic = { vm.navigate(NavDestination.DIAGNOSTIC) }
                                    )

                                    NavDestination.DIAGNOSTIC -> com.openlauncher.app.ui.screen.DiagnosticScreen(
                                        vehicleVm = vehicleVm,
                                        accent    = accent,
                                        onBack    = { vm.navigate(NavDestination.SETTINGS) }
                                    )

                                    NavDestination.PHONE -> PhoneScreen(
                                        vehicleVm = vehicleVm,
                                        accent    = accent,
                                        onBack    = { vm.navigate(NavDestination.HOME) }
                                    )
                                }
                            }
                        }

                        if (isBottomBar) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                mainPane(Modifier.weight(1f).fillMaxWidth())
                                androidx.compose.material3.HorizontalDivider(color = layoutDivColor)
                                sidebarContent()
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxSize()) {
                                val vDivider: @Composable () -> Unit = {
                                    androidx.compose.material3.VerticalDivider(
                                        modifier = Modifier.fillMaxHeight(),
                                        color    = layoutDivColor
                                    )
                                }
                                if (settings.sidebarPosition == SidebarPosition.LEFT) {
                                    sidebarContent()
                                    vDivider()
                                }
                                mainPane(Modifier.weight(1f).fillMaxHeight())
                                if (settings.sidebarPosition == SidebarPosition.RIGHT) {
                                    vDivider()
                                    sidebarContent()
                                }
                            }
                        }

                        // The call, above every screen of the launcher — unless
                        // CarPlay / Android Auto is running: the call is theirs
                        // then, and only a small bar says so (Projection).
                        if (bt.inCall && projecting && !showCallAnyway) {
                            ProjectionCallBar(
                                accent           = accent,
                                onOpenProjection = projectionPackage?.let { pkg -> { vm.launchApp(pkg) } },
                                onShowControls   = { showCallAnyway = true },
                                modifier         = Modifier.align(androidx.compose.ui.Alignment.TopCenter)
                            )
                        } else if (bt.inCall) {
                            val contacts = bt.contacts
                            CallOverlay(
                                bt            = bt,
                                contacts      = contacts,
                                accent        = accent,
                                onAnswer      = { vehicleVm.phone.answer() },
                                onReject      = { vehicleVm.phone.reject() },
                                onHangUp      = { vehicleVm.phone.hangUp() },
                                onMute        = { muted -> vehicleVm.phone.setMicMuted(muted) },
                                onToggleAudio = { vehicleVm.phone.toggleCallAudio() },
                                onKey         = { c -> vehicleVm.phone.key(c) }
                            )
                        }
                    }
                }
            }
            } // CompositionLocalProvider
        }
    }

    /** Steering-wheel buttons, for the unit verification's report (nothing else is done with them). */
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        runCatching { vehicleVm.verification.recordKey(event) }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        vm.refreshConnectivity()
        vm.refreshMedia()
    }

    override fun onStop() {
        super.onStop()
        vm.stopLocationUpdates()
    }

    override fun onStart() {
        super.onStart()
        vm.startLocationUpdates()
    }
}

/** The vendor's Bluetooth phone app, replaced by the Phone screen. */
private const val VENDOR_BT_PACKAGE = "com.syu.bt"
