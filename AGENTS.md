# PixelPods — Project Rules & Architecture

## Stack & Toolchain
- Native Android: Kotlin + Jetpack Compose + Material 3 (Compose BOM `2026.06.01`) + Jetpack Glance (`1.1.1`)
- Build: Gradle 9.3.1, AGP 9.0.1 (built-in Kotlin), `compileSdk = 36`, `minSdk = 35`, `targetSdk = 36`, JVM 17 target
- Key library: `org.lsposed.hiddenapibypass:hiddenapibypass:6.1` (only non-AndroidX external runtime lib)

## Build & Test Commands (PowerShell)
- Unit tests: `.\gradlew.bat testDebugUnitTest`
- Debug APK: `.\gradlew.bat assembleDebug`
- Release R8 APK: `.\gradlew.bat assembleRelease`

## Strict Invariants
- **Permissions:** NO `INTERNET`, NO `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`, NO telephony permissions. `BLUETOOTH_SCAN` MUST carry `neverForLocation`. Any foreground service MUST declare `foregroundServiceType="connectedDevice"` and guard `startForeground` on `BLUETOOTH_CONNECT`.
- **Dependencies:** Keep APK ultra-lean. Do NOT add `material-icons-extended`, Hilt, Room, Retrofit, Gson, Lottie, Coil, or DataStore. Draw custom vector icons in `ui/icons/PixelPodsIcons.kt`.
- **Protocol Separation:** Keep pure-Kotlin protocol parsers (`BleContinuityParser`, `AapPackets`) and capability registry (`HeadphoneModel`) free of Android framework types so they stay 100% JVM unit-testable and extensible to future AirPods/Android devices.
- **Android 17 Socket Safety:** L2CAP `InputStream.read()` loops MUST exit on `bytesRead == -1`.

## Git & Verification Discipline
- **Commits:** Keep commits frequent, small, and atomic using Conventional Commits (`feat`, `fix`, `test`, `build`, `chore`, `docs`).
- **Pre-Commit Checks:** Run `.\gradlew.bat testDebugUnitTest` (and `assembleDebug` / `assembleRelease` for milestone or build changes), scan diffs for secrets/debug leftovers, and verify `git status` before committing.

## Milestones
- **M1 (Done):** Foundation, Impeccable setup, BLE `0x2720` + Classic L2CAP `PSM 0x1001` engine, `PodsSessionEngine`, Home Hub (battery, 4 listening modes, One-Bud ANC, Conversation Awareness, Adaptive slider), Protocol Lab.
- **M2 (Done):** Live in-ear auto-pause/resume (1-bud out + configurable 60s grace window), auto-connect on lid open, Personalized Volume (`0x26`), Loud Sound Reduction (`0x33`), Persistent Notification quick actions, Quick Settings Tile.
- **M3 (Done):** Press & Hold ANC mode remapping (`0x1A`), Swipe Volume (`0x25`), Press Speed (`0x17`) & Hold Duration (`0x18`), Call Controls (`0x24`), Mic selection (`0x01`), Tone Volume (`0x1F`), Case Sounds (`0x31`), Rename (`0x1A 0x00 0x01`), safe Find Buds chime, Low-Battery hysteresis alerts (`<=15%`).
- **M4 (Done):** Case-Open translucent sheet (overlay + heads-up notification fallback), Material 3 Glance Widget, custom PixelPods Material You adaptive vector icon, Android 36.1 emulator Light/Dark/1.3× font-scale verification & `DESIGN.md`.
