package com.openlauncher.app.ui.phone

/**
 * Whether CarPlay or Android Auto is running, so the launcher's call overlay
 * stays out of the way: with a projection up, the phone sends calls into it
 * (and its own call screen), not to the head unit's Bluetooth.
 *
 * Two signals, either is enough:
 * - a projection app holds a live media session (playing, paused, buffering):
 *   the vendor's CarLink, or the apps chosen as CarPlay / Android Auto in the
 *   settings, or Google's Android Auto receiver;
 * - MAIN U_ECARLINK_ON (67) is non-zero. Its meaning comes from the vendor's
 *   name only and is to be confirmed on the car.
 *
 * The launcher never brings itself to the front for a call, so a projection on
 * screen is never covered; this rule decides what the launcher shows when the
 * user comes back to it during such a call.
 */
object Projection {

    const val VENDOR_CARLINK = "com.syu.carlink"
    private const val GOOGLE_AUTO = "com.google.android.projection.gearhead"

    fun packages(carPlayPackage: String, androidAutoPackage: String): Set<String> =
        setOf(VENDOR_CARLINK, GOOGLE_AUTO, carPlayPackage, androidAutoPackage)
            .filter { it.isNotBlank() }.toSet()

    fun active(
        livePackages: Set<String>,
        carPlayPackage: String,
        androidAutoPackage: String,
        ecarlinkOn: Int?
    ): Boolean =
        (ecarlinkOn ?: 0) != 0 ||
            livePackages.any { it in packages(carPlayPackage, androidAutoPackage) }
}
