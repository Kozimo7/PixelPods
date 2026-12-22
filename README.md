# PixelPods

A rootless, privacy-first, native **Material 3** Android companion for **Apple AirPods Pro 3** built for **Google Pixel** (Android 16 QPR3+ / Android 17).

PixelPods communicates directly over **BLE Continuity** (`0x004C` / `0x2720`) and **Bluetooth Classic L2CAP** (`PSM 0x1001`, Apple Accessory Protocol) without root, Xposed, location access, or internet access, packaged into an ultra-lean R8-shrunk APK with uncompressed DEX for direct ART mmap.

---

## Features

### Battery, Case Lid & Acoustic Intelligence
- **1% Battery, Proximity Keys & Placement Tracking:** Left, Right, and MagSafe Case percentages (with `0x05` Charging Optimized support), charging indicators, ear placement (`In ear`, `Out`, `In case`, `Offline` for AAP `0x06` `0x03`), and reliable `CaseLidState` (`Lid open`, `Closed`, `Empty`, `--`). Fixed AAP `0x08` Primary Pod decoding (`0x01`=Left, `0x02`=Right) keeps Left/Right in-ear and charging states accurate across dynamic primary-bud swaps, backed by automatic L/R mismatch detection and a **Swap Left / Right telemetry** override in Protocol Lab. Automatically requests AAP `0x30`/`0x31` Proximity Keys (`IRK` + `ENC_KEY`) so your AirPods' rotating BLE RPA addresses are cryptographically verified and Continuity payloads decrypt to exact `BLE 1%` readings even before Classic L2CAP finishes connecting.
- **All 4 Listening Modes:** `Off` (with `0x34` Allow Off TX & echo), `Transparency`, `Adaptive` (with inline Adaptive Noise Control slider), and `Noise Cancelling` — working with **one or both buds** (`One-Bud ANC` enabled by default).
- **Acoustic Intelligence:** `Conversation Awareness`, `Personalized Volume`, and `Loud Sound Reduction`.

### Multi-Band Equalizer Tab
- **10-Band Auto Hybrid EQ (`DynamicsProcessing`):** Dedicated **Equalizer** bottom tab with a smooth monotone-cubic frequency-response curve, 10 vertical band faders (`31 Hz–16 kHz`, `±12 dB`, `0.5 dB` steps, tap/drag/double-tap-to-zero), and **Only when AirPods connected** auto-bypass so Pixel speakers stay untouched.
- **Headroom & Presets:** Automatic anti-clipping preamp headroom calculation (or manual `-12..+6 dB` preamp), soft anti-clipping limiter, 6 built-in presets (`Flat`, `Bass Boost`, `Vocal`, `Treble`, `V-Shape`, `Neutral / Studio`), full custom preset management (Save, Update, Rename, Duplicate, Delete — up to 32 custom presets), and **AutoEQ / Wavelet `GraphicEQ:`** clipboard import/export with log10-frequency resampling.
- **AirPods Hardware 3-Band EQ (AAP `0x63`):** Optional toggle and `Low` / `Mid` / `High` (`0–100`, `50` neutral) controls for AirPods Pro 3 built-in DSP on firmware `9A+`.

### Live Automation & Power Efficiency
- **In-Ear Auto Play/Pause:** Pauses media automatically when one AirPod leaves your ear (350 ms debounce, call-mode guard) and resumes on re-insertion within a configurable grace window (`Off`, `30s`, `60s` default, `2 min`, or `Always`).
- **Auto-Connect on Lid Open:** Triggers Classic `A2DP`/`HEADSET` audio profile connection and opens the AAP L2CAP socket when your case lid opens nearby (`>= -72 dBm` proximity guard), deduplicated against Classic ACL connections.
- **Screen-Aware Scanning & Connected-Only FGS:** Keeps BLE Continuity scanning active while the screen is on (using short balanced bursts stepped down to low-power so lid-open transitions update live even while connected), stops active `ScanCallback` scanning when the screen turns off, hands off idle detection to a hardware-filtered `PendingIntent` scan (`BleScanReceiver`) that remains armed across screen-off disconnect (short-circuiting immediately while screen is off unless lid auto-connect is enabled), and tears down `PixelPodsService` cleanly after disconnect so zero idle foreground service or notification lingers.

### Stem Controls, Audio & Device
- **Controls & Gestures:** Press & Hold ANC mode cycling (`0x1A`), Stem Volume Swipe (`0x25`), Press Speed (`0x17`), Hold Duration (`0x18`), and Call Controls (`0x24` mute/unmute & end call, including `0x00` single-press mute echo).
- **Audio & Device:** Microphone selection (`Automatic`, `Always Left`, `Always Right`), dual-byte Tone Volume (`0x1F`, `15%–100%`), Charging Case Sounds (`0x31`), Rename AirPods (`0x1A 0x00 0x01`), safe localized **Find Buds** stereo chime (automatically blocks or stops playback if a bud is in-ear), and per-cycle **Low-Battery Alerts** (`<= 15%`, re-arms at charging or `>= 20%`).

### Native Pixel Surfaces
- **Floating Case-Open Overlay:** Pops up smoothly over your homescreen via `WindowManager` (`CaseOpenOverlayController` with optional `SYSTEM_ALERT_WINDOW`, swipe-down / auto-dismiss on inactivity or case close) and falls back gracefully to a high-priority heads-up notification (`CaseOpenSheetActivity`). Includes a built-in 2-step **Android 15–17 Sideloaded Restricted Settings** unlock guide (`Open App Info` → `⋮` → `Allow restricted settings` → `Allow overlay`).
- **Persistent Notification (Connected Only):** Live L/R/Case battery and 1-tap mode action buttons while AirPods are connected.
- **Quick Settings Tile:** Active Pixel tile displaying live battery/mode and cycling Noise Control modes.
- **Native Material You Widget:** Ultra-lean `AppWidgetProvider` + `RemoteViews` home screen widget using Android dynamic system colors (Light & Dark), live battery pills, 1-tap mode switching, and O(1) zero-work skip when unpinned.
- **Protocol Lab:** Built-in hardware diagnostics (Case Lid, Proximity Keys, Hardware EQ `0x63`, L/R mismatch alerts & Swap L/R calibration override, Test Popup trigger), Android 17 `CompanionDeviceManager` association, raw hex TX probing, and on-demand copyable TX/RX/BLE packet logs.

---

## Hardware, Codecs & Apple-Locked Limits

- **Supported Codecs (Pixel 10 Pro ↔ AirPods Pro 3):** Streams **AAC** (with SBC fallback) over A2DP and **mSBC** over HFP for calls.
- **Model Support:** AirPods Pro 3 flagship, plus capability-driven profiles for AirPods Pro 2 (USB-C & Lightning), AirPods Pro (1st gen), AirPods 4 (ANC & standard), and AirPods 3.
- **Apple-Locked (Unavailable on Android):** PPG Heart Rate workout sensor, Clinical Hearing Test / Hearing Aid, U2 Ultra Wideband Precision Finding, LE Audio / LC3, iCloud auto-switching, and firmware updates.

---

## Privacy, Least-Privilege Permissions & Footprint

- **Offline by Construction:** Zero `INTERNET`, zero `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`, zero telephony permissions, and zero `WAKE_LOCK` / `ACCESS_NETWORK_STATE` / `RECEIVE_BOOT_COMPLETED` (`BLUETOOTH_SCAN` carries `neverForLocation`).
- **Android 17 Background Compliance:** Uses `CompanionDeviceManager` + `CompanionDeviceService` presence observation and an on-demand `connectedDevice` foreground service guarded on `BLUETOOTH_CONNECT`.
- **Ultra-Lean Stack:** Jetpack Compose + Material 3 (BOM `2026.06.01`), lightweight Compose back-stack (no `navigation-compose`), native Material You `RemoteViews` AppWidget (no Glance / WorkManager / Room / DataStore / Protobuf), `HiddenApiBypass 6.1`, hand-authored vector icons (`PixelPodsIcons.kt`), `allowBackup="false"`, English locale filtering, and R8 minification/resource shrinking (`~2.38 MiB` release APK, `~1.18 MiB` gzip download).

---

## Architecture

```text
app/src/main/java/com/pixelpods/app/
├── model/          # Capability registry (HeadphoneModel) & immutable state/actions (PodsState, EqModels)
├── protocol/       # Pure-Kotlin engines (0 Android imports, JVM unit-tested)
│   ├── BleContinuityParser.kt
│   ├── ProximityCrypto.kt
│   ├── AapPackets.kt
│   ├── PodsSessionEngine.kt
│   ├── EqEngine.kt
│   ├── AutomationEngine.kt
│   └── BatteryAlertEngine.kt
├── bluetooth/      # Android 17 L2CAP transport, BLE scanner + BleScanReceiver, CDM, connected-only FGS, QS Tile, DynamicsProcessing EQ & Media/Audio adapters
├── data/           # PodsRepository & private SharedPreferences store (incl. Proximity Keys & EQ presets)
├── ui/             # Material 3 Expressive screens (Home, Equalizer, Controls, AudioDevice, ProtocolLab), CaseOpenOverlayController & CaseOpenSheetActivity
└── widget/         # Native Material You RemoteViews AppWidget (PixelPodsWidget & PixelPodsWidgetReceiver)
```

See [PRODUCT.md](PRODUCT.md), [DESIGN.md](DESIGN.md), and [AGENTS.md](AGENTS.md) for product truth, design tokens, and engineering invariants.

---

## Build, Test & Install (Windows PowerShell)

```powershell
# Run JVM unit tests and Android Lint
.\gradlew.bat testDebugUnitTest lintDebug

# Build Debug and R8-shrunk Release APKs and verify merged release manifest invariants
.\gradlew.bat assembleDebug assembleRelease verifyReleaseManifestInvariants

# Install Debug APK on a connected Pixel via ADB
& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install -r "app\build\outputs\apk\debug\app-debug.apk"
```

After installing, open **PixelPods**, grant Bluetooth access, and open **Protocol Lab** (terminal icon in the top bar) to tap **Associate CDM** and **Connect L2CAP** on your paired AirPods Pro 3.
