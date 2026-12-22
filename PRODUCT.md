# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

Native Android — Kotlin + Jetpack Compose + Material 3 (Dynamic Color / Expressive) + lightweight Compose back-stack + native Material You `RemoteViews` AppWidget (`AppWidgetProvider`), Gradle 9.3.1, minSdk 35, targetSdk 36, rootless stock Pixel 10 Pro (Android 17).

## Users

Primary user is a Google Pixel 10 Pro owner on stock, unrooted Android 17 using Apple AirPods Pro 3 daily who wants native-grade AirPods control without ecosystem lock-in, root, or app bloat.

## Product Purpose

Deliver a fast, private, first-party-feeling Pixel companion for AirPods Pro 3 — accurate 1% L/R/Case battery tracking, full listening mode control (Off, Transparency, Adaptive, Active Noise Cancellation) working with one or both buds, acoustic intelligence (Conversation Awareness, Adaptive Audio, Personalized Volume, Loud Sound Reduction), in-ear auto-pause/resume with a configurable grace window, auto-connect on lid open, stem press and swipe customization, and native Pixel surfaces.

## Positioning

Rootless Classic L2CAP (`PSM 0x1001`) AAP + BLE Continuity (`0x004C` / `0x2720`) engine built cleanly with a capability-driven headphone model registry (AirPods Pro 3 flagship first, cleanly supporting AirPods Pro 1/2, AirPods 3, and AirPods 4 / 4 ANC), strictly offline by construction (zero `INTERNET`, zero `LOCATION`, zero telephony permissions, zero background WorkManager wake locks), and ultra-small APK footprint.

## Operating Context

Quick one-thumb interactions on a 6.3-inch 120Hz Pixel 10 Pro (often mid-commute, in varied ambient light, one-handed), backed by reliable Android 17 `CompanionDeviceManager` association, a connected-only `connectedDevice` foreground service, and screen-aware / hardware-offloaded `PendingIntent` BLE watching.

## Capabilities and Constraints

- **M1–M4 + Case-Lid & Footprint Upgrades Implemented:**
  - **M1:** CompanionDeviceManager + `PixelPodsCompanionService` presence observation, BLE Continuity `0x004C`/`0x2720` parser (`BleContinuityParser`), pure-Kotlin `ProximityCrypto` (AAP `0x30`/`0x31` IRK RPA owner verification & `ENC_KEY` AES-128-ECB `BLE 1%` decryption), rootless Classic L2CAP `PSM 0x1001` AAP transport (`AndroidL2capAapTransport`), pure-Kotlin `PodsSessionEngine`, `CaseLidState` (`OPEN`/`CLOSED`/`NOT_IN_CASE`/`UNKNOWN`), 1% L/R/Case battery & charging state (including `0x05` Charging Optimized), Off/Transparency/Adaptive/ANC switching + Allow Off (`0x34` TX & echo), One-Bud ANC (`0x1B`), Conversation Awareness (`0x28`), Adaptive Noise Level (`0x2E`), and live Protocol Lab with raw hex TX & redacted release addresses.
  - **M2:** Pure-Kotlin `AutomationEngine` for live in-ear auto-pause/resume (1-bud removed pause, 350ms debounce, call-mode guard, configurable Off/30s/60s/2m/Always grace window) and lid-open rising-edge / Classic ACL deduplicated auto-connect (`A2DP`/`HEADSET` + L2CAP), Personalized Volume (`0x26`), Loud Sound Reduction (`0x33`), connected-only `PixelPodsService` FGS lifecycle with screen-aware burst/low-power BLE scanning + idle hardware-offloaded `PendingIntent` scan (`BleScanReceiver`), Persistent Notification quick mode actions, and Android Quick Settings Tile (`PixelPodsTileService`).
  - **M3:** Press & Hold ANC mode cycling (`0x1A`), Stem Volume Swipe (`0x25`), Press Speed (`0x17`), Hold Duration (`0x18`), Call Controls (`0x24`, including `0x00` single-press mute echo), Mic Selection (`0x01`), dual-byte Tone Volume (`0x1F`), Charging Case Sounds (`0x31`), Rename AirPods, safe localized Find Buds chime (`FindBudsPlayer` with in-ear hearing protection), and per-cycle Low-Battery hysteresis alerts (`BatteryAlertEngine`).
  - **M4:** Floating Material 3 `WindowManager` Case-Open Overlay (`CaseOpenOverlayController`, auto-dismissing on inactivity or case close, with a 2-step Android 15–17 sideloaded Restricted Settings unlock guide in Home & Automation sheet) with `CaseOpenSheetActivity` heads-up notification fallback, native Material You `RemoteViews` Home Screen Widget (`PixelPodsWidget` / `PixelPodsWidgetReceiver`, O(1) zero-work skip when unpinned), custom PixelPods Material You adaptive vector icon, emulator visual verification (Light, Dark, `1.3x` font scale), and `DESIGN.md`.
  - **M5 (Equalizer & L/R Telemetry Accuracy):** Top-level 2-tab `NavigationBar` (**Pods** + **Equalizer**), 10-band Android `DynamicsProcessing` Auto Hybrid EQ (`EqEngine` + live session/global attachment, AirPods-only auto-bypass, auto-preamp headroom & anti-clipping limiter, interactive monotone-cubic frequency-response curve & vertical band faders, built-in + custom preset CRUD, AutoEQ/Wavelet `GraphicEQ:` import/export), AirPods Pro 3 AAP `0x63` 3-band hardware EQ (firmware `9A+`), fixed AAP `0x08` primary-pod (`0x01=Left, 0x02=Right`) & `0x06` (`0x03=Disconnected` / `"Offline"`) parsing, and Protocol Lab L/R mismatch detection with a live Swap Left/Right calibration override.
- **Excluded / Apple-Locked:** Head Gestures excluded by user choice; PPG Heart Rate sensor, clinical Hearing Test/Hearing Aid, U2 Precision Find My, LE Audio/LC3, firmware updates, and iCloud switching are hardware/crypto-locked to Apple devices.
- **Security & Footprint Constraints:** Zero `INTERNET`, zero `ACCESS_*_LOCATION`, zero telephony permissions, and zero `WAKE_LOCK` / `ACCESS_NETWORK_STATE` / `RECEIVE_BOOT_COMPLETED`; `neverForLocation` on `BLUETOOTH_SCAN`; `allowBackup="false"`; R8 minification + resource shrinking + English locale filtering; no Glance, WorkManager, Navigation Compose, Room, DataStore, or bloated icon/DI/network dependencies.

## Brand Commitments

App name **PixelPods**, package `com.pixelpods.app`; Material 3 UI design tailored for Android Pixel with custom adaptive vector icon (and Material You monochrome layer).

## Product Principles

1. Authentic Material 3 Pixel native — never iOS UI wearing an Android skin.
2. Strict least-privilege & offline by construction — only Bluetooth and companion surface permissions.
3. Hardware-verified protocol truth over guesswork — validate real `0x2720` BLE and `0x1001` AAP frames on device.
4. Lean footprint — minimal dependencies, R8 shrinking, native RemoteViews widget, zero idle background wakeups, and vector graphics.

## Accessibility & Inclusion

48×48 dp minimum touch targets, scalable `sp` typography verified at 1.3× font scale, tabular numerals (`tnum`) for battery and hex telemetry, system Remove Animations & predictive Back gesture support, and first-class Light and Dark schemes with ≥4.5:1 contrast.
