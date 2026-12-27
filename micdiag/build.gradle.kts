import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

plugins {
    id("com.android.application")
}

/**
 * MicDiag: a test APK, separate from the launcher, for the head unit's silent
 * microphone. Its own applicationId, so it installs beside the launcher and can
 * be removed without touching it.
 *
 * It does not copy the launcher's link to com.syu.ms: the source directories
 * below compile the launcher's own SyuBridge, SyuCommandPolicy, MicProbe and
 * VendorApkExporter into this APK, so the command policy (MAIN: C_MIC_TYPE only,
 * module 7: nothing) is the same code in both, and cannot drift.
 */
val buildStamp: String = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
    .apply { timeZone = TimeZone.getDefault() }
    .format(Date())

android {
    namespace = "com.openlauncher.micdiag"
    compileSdk {
        version = release(36) { minorApiLevel = 1 }
    }

    defaultConfig {
        applicationId = "com.openlauncher.micdiag"
        minSdk = 21
        // 29 on purpose: a sideloaded diagnostic tool that writes its report to
        // /sdcard/MicDiag/ and reads every installed package. Targeting 29 keeps
        // legacy external storage (requestLegacyExternalStorage) and no package
        // visibility filtering; never published to a store.
        targetSdk = 29
        versionCode = 1
        versionName = "0.1.0-$buildStamp"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        aidl = true
    }

    sourceSets {
        getByName("main") {
            // Shared with the launcher, compiled as is (see the note at the top).
            // Kotlin directories: AGP 9's built-in Kotlin does not compile what
            // the deprecated java.srcDir() adds.
            kotlin.directories += listOf(
                "../app/src/main/java/com/openlauncher/app/syu",
                "../app/src/main/java/com/openlauncher/app/diagnostic",
                "../app/src/main/java/com/syu"
            )
            aidl.directories += "../app/src/main/aidl"
        }
    }
}

/** A stamped copy of the debug APK in apk/, like the launcher's. */
val copyDebugApk by tasks.registering(Copy::class) {
    from(layout.buildDirectory.file("outputs/apk/debug/micdiag-debug.apk"))
    into(rootProject.layout.projectDirectory.dir("apk"))
    rename { "micdiag-$buildStamp.apk" }
}

tasks.matching { it.name == "assembleDebug" }.configureEach {
    finalizedBy(copyDebugApk)
}

dependencies {
    // FileProvider, to share the report.
    implementation("androidx.core:core:1.15.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
