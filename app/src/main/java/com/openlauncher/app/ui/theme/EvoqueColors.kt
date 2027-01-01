package com.openlauncher.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The palette from the Evoque design handoff (bronze/graphite, warm rather
 * than the app's default cool near-black).
 *
 * One hybrid theme, used at every hour rather than switched between a dark
 * night variant and a pale day one (an earlier version of this file had
 * both). Most factory dash clusters do the same: a single dark, matte
 * theme relies on the screen's own brightness and anti-glare coating for
 * daylight legibility, rather than on a lighter palette — which also means
 * the contrast work already tuned for the map (see
 * `OfflineMapStore.recolourForEvoque`) never needed a second, separately
 * balanced light variant.
 *
 * Kept as its own literal set rather than folded into `Theme.kt`'s
 * `darkColorScheme`/`lightColorScheme`, matching how every other screen
 * already hardcodes its own hex literals (see `SettingsScreen.kt`,
 * `AppLibraryScreen.kt`) — there is no central surface-token file here to
 * extend instead.
 *
 * The bronze accent is the *default* accent for these screens, not a forced
 * one: callers pass `settings.accentColor` through and only fall back to
 * [Bronze] when nothing else applies, so a user who has personalised their
 * accent colour keeps seeing it here too.
 *
 * The muted/faint text alphas below were raised a notch after real daylight
 * testing: low-alpha ink read as "gone" rather than "subtle" once the sun
 * was on the screen, the ambient light behind it winning out. Still
 * translucent, just no longer thin enough to disappear.
 *
 * [GlassSurface]/[GlassBorder]/[GlassHighlight] are the opposite case: the
 * panels built from them (the dock, the nav-summary/search chip, the map's
 * own floating buttons) are supposed to stay see-through glass rather than
 * go opaque — that's the look asked for. Legibility there comes from each
 * panel's own content getting a small high-contrast backdrop of its own
 * (see Sidebar's per-icon chip), not from thickening the glass itself.
 */
object EvoqueColors {
    val Bronze        = Color(0xFFC2A878)
    val Graphite       = Color(0xFF0B0A09)
    val GraphiteRaised = Color(0xFF12110F)
    val Ink            = Color(0xFF080706)
    val Ivory          = Color(0xFFECE8E1)
    val IvoryMuted     = Color(0xFFECE8E1).copy(alpha = 0.64f)
    val IvoryFaint     = Color(0xFFECE8E1).copy(alpha = 0.30f)
    val GlassSurface   = Color(0xFF141210).copy(alpha = 0.46f)
    val GlassBorder    = Color(0xFFECE8E1).copy(alpha = 0.3f)
    val GlassHighlight = Color(0xFFFFFFFF).copy(alpha = 0.12f)
}
