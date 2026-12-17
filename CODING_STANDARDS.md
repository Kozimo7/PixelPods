# PixelPods Coding Standards (Review Rubric)

This rubric covers **judgement calls** for code review. Mechanical invariants (manifest permissions, banned dependencies, pure-Kotlin `model/`/`protocol/` imports, Android Lint, R8 rules) are enforced automatically by `ArchitectureInvariantsTest`, `verifyReleaseManifestInvariants`, and `lintDebug`.

## 1. Coroutine & L2CAP Socket Lifecycle
- Every `connect()` call must own a monotonic generation token (`attemptSeq`) so a stale `readLoop` or canceled connection attempt can never close or clear a newer replacement socket.
- Serialize socket writes (`Mutex`) and keep `InputStream.read()` loops exiting cleanly on `bytesRead == -1` (Android 17 EOF behavior) and `CancellationException` rethrown.
- `PixelPodsService` uses `START_NOT_STICKY` and checks `BluetoothPermissions.hasConnect(this)` before calling `startForeground(..., FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)` to prevent `SecurityException` or background FGS crashes.

## 2. AirPods Hardware Semantics & Safety
- Never hardcode AAP `primary` / `secondary` ear placements (`0x06`) to Left / Right without checking `isFlipped` (BLE `0x2720`) or `PrimaryPodUpdate` (`0x08`). AirPods dynamically swap primary role depending on which bud leaves the case first.
- Preserve the hearing-protection guard in `FindBudsPlayer`: never play the localization chime at full gain when either bud is `IN_EAR`.
- Keep all pure-Kotlin protocol and session logic decoupled from Android Context/Bluetooth objects behind explicit port interfaces (`AapTransport`, `MediaControlPort`, `BluetoothProfilePort`, `FindBudsPort`).

## 3. Compose & Material 3 Craft
- Use stable, monotonic IDs for `LazyColumn` keys (never `timestamp + text`, which collides within 1 ms).
- Check compact controls (segmented mode bar, chips, list trailing pills) at `1.3x` font scale so labels wrap or resize cleanly without horizontal clipping.
- Keep Light and Dark system bars readable (`SystemBarStyle.auto` matching theme) and ensure release builds redact Bluetooth MAC addresses via `BluetoothPermissions.redactAddress`.
- Keep interactive touch targets at least `48x48 dp` and follow `DESIGN.md` tonal surface hierarchy (no drop shadows or raw iOS chrome).

## 4. Release R8 Discipline
- Whenever adding a new Jetpack library, reflection target, or `androidx.startup` initializer, add explicit R8 full-mode keep rules (`<init>()`) if needed and smoke-test the signed R8 release APK on an emulator or device (`pidof` + empty `logcat -b crash`).
