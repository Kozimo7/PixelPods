# PixelPods

A rootless, privacy-first, native **Material 3** Android companion for **Apple AirPods Pro 3** built for **Google Pixel** (Android 16 QPR3+ / Android 17).

PixelPods communicates directly over **BLE Continuity** (`0x004C` / `0x2720`) and **Bluetooth Classic L2CAP** (`PSM 0x1001`, Apple Accessory Protocol) without root, Xposed, location access, or internet access, packaged into a ~2.8 MB R8-shrunk APK.

---

## Features

### Battery, Listening Modes & Acoustic Intelligence
- **1% Battery & Placement Tracking:** Left, Right, and MagSafe Case percentages, charging indicators, and placement status (`In ear`, `Out`, `In case`, `Lid open`).
- **All 4 Listening Modes:** `Off` (with `0x34` Allow Off), `Transparency`, `Adaptive` (with inline Adaptive Noise Control slider), and `Noise Cancelling` — working with **one or both buds** (`One-Bud ANC` enabled by default).
- **Acoustic Intelligence:** `Conversation Awareness`, `Personalized Volume`, and `Loud Sound Reduction`.

### Live Automation
- **In-Ear Auto Play/Pause:** Pauses media automatically when one AirPod leaves your ear (350 ms debounce, call-mode guard) and resumes on re-insertion within a configurable grace window (`Off`, `30s`, `60s` default, `2 min`, or `Always`).
- **Auto-Connect on Lid Open:** Triggers Classic `A2DP`/`HEADSET` audio profile connection and opens the AAP L2CAP socket when your case lid opens nearby (`>= -72 dBm` proximity guard).

### Stem Controls, Audio & Device
- **Controls & Gestures:** Press & Hold ANC mode cycling (`0x1A`), Stem Volume Swipe (`0x25`), Press Speed (`0x17`), Hold Duration (`0x18`), and Call Controls (`0x24` mute/unmute & end call).
- **Audio & Device:** Microphone selection (`Automatic`, `Always Left`, `Always Right`), Tone Volume (`15%–100%`), Charging Case Sounds (`0x31`), Rename AirPods (`0x1A 0x00 0x01`), safe localized **Find Buds** stereo chime (automatically blocks or stops playback if a bud is in-ear), and per-cycle **Low-Battery Alerts** (`<= 15%`, re-arms at charging or `>= 20%`).

### Native Pixel Surfaces
- **Case-Open Translucent Sheet:** Pops up via optional `SYSTEM_ALERT_WINDOW` overlay or falls back gracefully to a high-priority heads-up notification.
- **Persistent Notification:** Live L/R/Case battery and 1-tap mode action buttons.
- **Quick Settings Tile:** Active Pixel tile displaying battery/mode and cycling Noise Control modes.
- **Material 3 Glance Widget:** Home screen widget with live battery pills and instant mode switching.
- **Protocol Lab:** Built-in hardware diagnostics, Android 17 `CompanionDeviceManager` association, raw hex TX probing, and copyable TX/RX/BLE packet logs.

---

## Hardware, Codecs & Apple-Locked Limits

- **Supported Codecs (Pixel 10 Pro ↔ AirPods Pro 3):** Streams **AAC** (with SBC fallback) over A2DP and **mSBC** over HFP for calls.
- **Apple-Locked (Unavailable on Android):** PPG Heart Rate workout sensor, Clinical Hearing Test / Hearing Aid, U2 Ultra Wideband Precision Finding, LE Audio / LC3, iCloud auto-switching, and firmware updates.

---

## Privacy, Least-Privilege Permissions & Footprint

- **Offline by Construction:** Zero `INTERNET`, zero `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`, and zero telephony permissions (`BLUETOOTH_SCAN` carries `neverForLocation`).
- **Android 17 Background Compliance:** Uses `CompanionDeviceManager` + `CompanionDeviceService` presence observation and a `connectedDevice` foreground service guarded on `BLUETOOTH_CONNECT`.
- **Ultra-Lean Stack:** Jetpack Compose + Material 3 (BOM `2026.06.01`), Jetpack Glance `1.1.1`, `HiddenApiBypass 6.1`, hand-authored vector icons (`PixelPodsIcons.kt`), `allowBackup="false"`, and R8 minification/resource shrinking (`~2.80 MB` release APK).

---

## Architecture

```text
app/src/main/java/com/pixelpods/app/
├── model/          # Capability registry (HeadphoneModel) & immutable state/actions (PodsState)
├── protocol/       # Pure-Kotlin engines (0 Android imports, JVM unit-tested)
│   ├── BleContinuityParser.kt
│   ├── AapPackets.kt
│   ├── PodsSessionEngine.kt
│   ├── AutomationEngine.kt
│   └── BatteryAlertEngine.kt
├── bluetooth/      # Android 17 L2CAP transport, BLE scanner, CDM, FGS, QS Tile, Media/Audio adapters
├── data/           # PodsRepository & SharedPreferences store
├── ui/             # Material 3 Expressive screens (Home, Controls, AudioDevice, ProtocolLab, CaseOpenSheet)
└── widget/         # Material 3 Glance AppWidget
```

See [PRODUCT.md](PRODUCT.md), [DESIGN.md](DESIGN.md), and [AGENTS.md](AGENTS.md) for product truth, design tokens, and engineering invariants.

---

## Build, Test & Install (Windows PowerShell)

```powershell
# Run JVM unit tests (25 tests across protocol, automation, alerts, and model registry)
.\gradlew.bat testDebugUnitTest

# Build Debug and R8-shrunk Release APKs
.\gradlew.bat assembleDebug assembleRelease

# Install Debug APK on a connected Pixel via ADB
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r "app\build\outputs\apk\debug\app-debug.apk"
```

After installing, open **PixelPods**, grant Bluetooth access, and open **Protocol Lab** (terminal icon in the top bar) to tap **Associate CDM** and **Connect L2CAP** on your paired AirPods Pro 3.
