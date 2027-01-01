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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.openlauncher.app.data.DayNightMode
import com.openlauncher.app.data.SidebarPosition
import com.openlauncher.app.data.GradientDirection
import com.openlauncher.app.model.NavDestination
import com.openlauncher.app.ui.components.Sidebar
import com.openlauncher.app.ui.screen.*
import com.openlauncher.app.ui.theme.OpenLauncherTheme
import com.openlauncher.app.ui.theme.accentFor
import com.openlauncher.app.viewmodel.LauncherViewModel

class MainActivity : ComponentActivity() {

    private val vm: LauncherViewModel by viewModels()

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
            val location    by vm.location.collectAsStateWithLifecycle()
            val obdStatus   by vm.obdStatus.collectAsStateWithLifecycle()
            val mapDownload by vm.mapDownload.collectAsStateWithLifecycle()
            // Resolving the style writes a file, so it is keyed on the settings
            // that change it rather than run on every recomposition. Both keys
            // matter: keyed on the PMTiles URL alone, switching to a tile
            // template left the old style in place and the source unchanged.
            val hasMapData = remember(settings.pmtilesUrl, settings.tileUrlTemplate) {
                vm.hasMapData()
            }
            val vehicle     by vm.vehicle.collectAsStateWithLifecycle()
            val bearing     by vm.compassBearing.collectAsStateWithLifecycle()
            val isDayModeVM by vm.isDayMode.collectAsStateWithLifecycle()
            val systemIsDark = isSystemInDarkTheme()
            val isDayMode = if (settings.dayNightMode == DayNightMode.SYSTEM) !systemIsDark else isDayModeVM
            // Tilted and recoloured to the Evoque bronze/graphite palette
            // (util/OfflineMapStore.recolourForEvoque) at all hours — the
            // dashboard is a single hybrid theme now rather than one that
            // swaps with day/night, so this no longer depends on isDayMode.
            val mapStyleUri = remember(settings.pmtilesUrl, settings.tileUrlTemplate) {
                vm.mapStyleUri(dayMode = false, tilted = true, warmPalette = true)
            }
            val pickerSlot      by vm.shortcutPickerSlot.collectAsStateWithLifecycle()
            val appPickerTarget by vm.appPickerTarget.collectAsStateWithLifecycle()
            val searchQuery   by vm.searchQuery.collectAsStateWithLifecycle()
            val searchResults by vm.searchResults.collectAsStateWithLifecycle()
            val activeRoute   by vm.activeRoute.collectAsStateWithLifecycle()
            val routeProgress by vm.routeProgress.collectAsStateWithLifecycle()
            // The Settings kill switch only hides the button/cards in
            // EvoqueHomeDashboard — this clears the underlying route too,
            // so turning search/routing back on later doesn't resurrect a
            // route that was active when it was switched off.
            LaunchedEffect(settings.searchRoutingEnabled) {
                if (!settings.searchRoutingEnabled) vm.cancelRoute()
            }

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
                                        if (shortcut.packageName.isNotEmpty()) {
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
                                    // The old modular widget grid (Vitals, Trip
                                    // Tracker, Soundboard, OBD/Vehicle detail,
                                    // Fuel, Altimeter, Now Playing, PIP,
                                    // CarPlay/Android Auto, hardware radio) has
                                    // been retired from Home in favour of the
                                    // fixed Evoque dashboard. The underlying
                                    // view-model plumbing for those features
                                    // (vm.playPause, vm.startPipPicker, the
                                    // hardware-radio controls, widget-grid CRUD,
                                    // etc.) is untouched and still runs — it's
                                    // just not surfaced in the UI right now.
                                    NavDestination.HOME -> EvoqueHomeDashboard(
                                        settings              = settings,
                                        location              = location,
                                        bearing               = bearing,
                                        vehicle               = vehicle,
                                        mapStyleUri           = mapStyleUri,
                                        hasMapData            = hasMapData,
                                        mapDownloadState      = mapDownload,
                                        accent                = accent,
                                        onDownloadArea        = { vm.downloadMapAroundMe() },
                                        onCancelDownload      = { vm.cancelMapDownload() },
                                        onOpenSearch          = { vm.navigate(NavDestination.SEARCH) },
                                        activeRoute           = activeRoute,
                                        routeProgress         = routeProgress,
                                        onCancelRoute         = { vm.cancelRoute() },
                                        // OfflineRouter/OfflineGeocoder need a live MapLibreMap to
                                        // query rendered features from (see their class docs) — this
                                        // is how the view model, which has no map of its own, gets one.
                                        onMapReady            = { map, w, h -> vm.setLiveMap(map, w, h) },
                                        // The dock now floats over this screen
                                        // (see the isBottomBar branch above)
                                        // rather than reserving its own row, so
                                        // the bottom-aligned readouts need the
                                        // clearance added back by padding
                                        // instead.
                                        dockInset             = if (isBottomBar) 68.dp else 0.dp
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

                                    NavDestination.SEARCH -> SearchScreen(
                                        query          = searchQuery,
                                        results        = searchResults,
                                        recents        = settings.recentDestinations,
                                        accent         = accent,
                                        onQueryChange  = { q -> vm.updateSearchQuery(q) },
                                        onResultClick  = { result -> vm.startRoute(result) },
                                        onRecentClick  = { place -> vm.startRouteToSaved(place) },
                                        onRecentRemove = { place -> vm.removeRecentDestination(place) },
                                        onClose        = { vm.navigate(NavDestination.HOME) }
                                    )

                                    NavDestination.SETTINGS -> SettingsScreen(
                                        settings  = settings,
                                        accent    = accent,
                                        onUpdate  = { block -> vm.updateSettings(block) },
                                        onReset   = { vm.resetSettings() },
                                        obdStatus = obdStatus,
                                        pairedObdAdapters = { vm.pairedObdAdapters() },
                                        mapDownload = mapDownload,
                                        onDownloadMap = { vm.downloadMapAroundMe() },
                                        onClearMaps = { vm.clearDownloadedMaps() }
                                    )
                                }
                            }
                        }

                        if (nav == NavDestination.HOME && isBottomBar) {
                            // The map is the whole point of this screen, so it
                            // runs full-bleed under the dock rather than being
                            // squeezed 68dp shorter to make room beside it —
                            // that shrink was making an already-dark map read
                            // as cramped on top of dark. The dock's own
                            // background is already translucent (see Sidebar's
                            // sidebarBg), so it reads as glass floating over
                            // the map, which is what the design called for
                            // anyway. Settings/Apps keep the space-sharing
                            // layout below: those are lists, and a floating
                            // dock over a list hides whatever sits under it.
                            Box(modifier = Modifier.fillMaxSize()) {
                                mainPane(Modifier.fillMaxSize())
                                Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                                    sidebarContent()
                                }
                            }
                        } else if (isBottomBar) {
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
                    }
                }
            }
            } // CompositionLocalProvider
        }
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
