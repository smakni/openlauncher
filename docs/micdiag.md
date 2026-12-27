# MicDiag — the microphone test APK

A separate app (`:micdiag`, applicationId `com.openlauncher.micdiag`) for the
head unit's microphone that records nothing — in a Bluetooth call, in CarPlay
or in an Android voice recorder. It installs beside the launcher and is removed
without touching it.

## Shared code, not a copy

`micdiag/build.gradle.kts` compiles the launcher's own directories
`app/src/main/java/com/openlauncher/app/syu`, `…/diagnostic`, `com/syu` and the
AIDL into the APK. So the link to `com.syu.ms` is the launcher's `SyuBridge`,
and every command goes through the same `SyuCommandPolicy`: MAIN only
`C_MIC_TYPE` (71), module 7 nothing (never `C_CANBUS_FRAME_TO_MCU`
1008/1012/1013). MicDiag itself only ever sends `C_MIC_TYPE` (0–15, the MCU
frame is `(1, 12, v + 240)`, one byte) and, on an explicit tap, `C_MIC_LEVEL`
(BT 23).

## What it does

One screen with: `C_MIC_TYPE` / `U_MIC_TYPE` (MAIN 107), `U_MIC_LEVEL`
(BT 32) / `C_MIC_LEVEL`, the AudioRecord source, the AudioManager mode
(normal / in_call / in_communication), speakerphone, Bluetooth SCO, Android's
microphone mute, a live meter, and the `getprop` keys containing
mic / codec / audio / lsec (with `sys.lsec.dmicMono`, `sys.lsec.dual_mic`,
`sys.lsec.clk_master` first).

**Lancer le reverse** (`ReverseRunner`): records the starting state, measures
every selected source once (baseline), then for each `C_MIC_TYPE` in the range
(0–15 by default) sends it, waits for `U_MIC_TYPE`, and measures every source
again — MicProbe's rules: 16 kHz only, one source at a time, a pause between
opens, the report written as it goes. Then it puts `C_MIC_TYPE` and the audio
settings back (finally block; and if the process died, at the next start from
`PendingRestore`), reads `U_MIC_LEVEL` and the properties again, exports the
vendor APKs (`com.syu.ms`, `com.syu.bt`, `com.syu.carlink`, factory/settings
packages) through `VendorApkExporter`, and writes
`/sdcard/MicDiag/micdiag-<date>.txt` and `.json`.

A measurement counts as **SIGNAL** when its peak reaches −30 dBFS or its RMS
−50 dBFS; **zéros** means ≥ 99 % of samples are exactly 0 (nothing routed);
**bruit** is a live input with only its noise floor.

## Build

`./gradlew :micdiag:assembleDebug` → `micdiag/build/outputs/apk/debug/micdiag-debug.apk`
(and a stamped copy in `apk/`). CI uploads it as the `micdiag-debug-apk`
artifact. `targetSdk` is 29 on purpose: legacy external storage for
`/sdcard/MicDiag` and no package-visibility filtering, for a sideloaded tool.
