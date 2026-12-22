# PixelPods — Project Rules & Navigation

## Navigation
- Product scope & constraints: [PRODUCT.md](PRODUCT.md)
- Visual design system & tokens: [DESIGN.md](DESIGN.md)
- Review rubric (judgement calls): [CODING_STANDARDS.md](CODING_STANDARDS.md)
- BLE `0x2720` & AAP `0x1001` byte tables: [docs/protocol.md](docs/protocol.md)
- Clean Light/Dark/1.3x emulator screenshots: [scripts/capture-review.ps1](scripts/capture-review.ps1)

## Stack & Toolchain
- Native Android: Kotlin + Jetpack Compose + Material 3 (Compose BOM `2026.06.01`) + lightweight Compose back-stack + native Material You `RemoteViews` AppWidget (`AppWidgetProvider`)
- Build: Gradle 9.3.1, AGP 9.0.1 (built-in Kotlin), `compileSdk = 36`, `minSdk = 35`, `targetSdk = 36`, JVM 17 target
- Key library: `org.lsposed.hiddenapibypass:hiddenapibypass:6.1` (only non-AndroidX external runtime lib)

## Build & Test Commands (PowerShell)
- Fast inner-loop check: `.\gradlew.bat testDebugUnitTest lintDebug`
- Release & manifest check: `.\gradlew.bat assembleRelease verifyReleaseManifestInvariants`
- Debug APK: `.\gradlew.bat assembleDebug`

## Strict Invariants (Enforced by Automated Checks)
- **Permissions:** NO `INTERNET`, NO `ACCESS_*_LOCATION`, NO telephony permissions, and NO `WAKE_LOCK`, `ACCESS_NETWORK_STATE`, or `RECEIVE_BOOT_COMPLETED` in merged manifests. `BLUETOOTH_SCAN` MUST carry `neverForLocation`. Foreground services MUST declare `foregroundServiceType="connectedDevice"` and guard `startForeground` on `BLUETOOTH_CONNECT`.
- **Dependencies:** Keep APK ultra-lean. Do NOT add `material-icons-extended`, Hilt, Room, Retrofit, Gson, Lottie, Coil, DataStore, Jetpack Glance, WorkManager, or Navigation Compose. Draw custom vector icons in `ui/icons/PixelPodsIcons.kt`.
- **Protocol Separation:** Keep pure-Kotlin packages (`model/`, `protocol/`) free of `android.*`/`androidx.*` imports.
- **Android 17 Socket Safety:** L2CAP `InputStream.read()` loops MUST exit on `bytesRead == -1` (via `readL2capFrames`).

## Git & Verification Discipline
- **Commits:** Frequent, small, atomic Conventional Commits (`feat`, `fix`, `test`, `build`, `chore`, `docs`, `ci`).
- **Pre-Commit Checks:** Run `.\gradlew.bat testDebugUnitTest lintDebug` (and `assembleRelease verifyReleaseManifestInvariants` for release/build/manifest changes) and verify `git status` before committing.
