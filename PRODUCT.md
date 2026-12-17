# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

Native Android — Kotlin + Jetpack Compose + Material 3 (Dynamic Color / Expressive) + Jetpack Glance `1.1.1`, Gradle 9.3.1, minSdk 35, targetSdk 36, rootless stock Pixel 10 Pro (Android 17).

## Users

Primary user is a Google Pixel 10 Pro owner on stock, unrooted Android 17 using Apple AirPods Pro 3 daily who wants native-grade AirPods control without ecosystem lock-in, root, or app bloat.

## Product Purpose

Deliver a fast, private, first-party-feeling Pixel companion for AirPods Pro 3 — accurate 1% L/R/Case battery tracking, full listening mode control (Off, Transparency, Adaptive, Active Noise Cancellation) working with one or both buds, acoustic intelligence (Conversation Awareness, Adaptive Audio, Personalized Volume, Loud Sound Reduction), in-ear auto-pause/resume with a configurable grace window, auto-connect on lid open, stem press and swipe customization, and native Pixel surfaces.

## Positioning

Rootless Classic L2CAP (`PSM 0x1001`) AAP + BLE Continuity (`0x004C` / `0x2720`) engine built cleanly with a capability-driven headphone model registry (AirPods Pro 3 flagship first, cleanly extensible to other AirPods and Android devices), strictly offline by construction (zero `INTERNET`, zero `LOCATION`, zero telephony permissions), and ultra-small APK footprint.

## Operating Context

Quick one-thumb interactions on a 6.3-inch 120Hz Pixel 10 Pro (often mid-commute, in varied ambient light, one-handed), backed by reliable Android 17 `CompanionDeviceManager` association and a `connectedDevice` foreground service.

## Capabilities and Constraints

- **M1–M4 Implemented:**
  - **M1:** CompanionDeviceManager + `PixelPodsCompanionService` presence observation, BLE Continuity `0x004C`/`0x2720` parser (`BleContinuityParser`), rootless Classic L2CAP `PSM 0x1001` AAP transport (`AndroidL2capAapTransport`), pure-Kotlin `PodsSessionEngine`, 1% L/R/Case battery & charging state, Off/Transparency/Adaptive/ANC switching + Allow Off (`0x34`), One-Bud ANC (`0x1B`), Conversation Awareness (`0x28`), Adaptive Noise Level (`0x2E`), and live Protocol Lab with raw hex TX & redacted release addresses.
  - **M2:** Pure-Kotlin `AutomationEngine` for live in-ear auto-pause/resume (1-bud removed pause, 350ms debounce, call-mode guard, configurable Off/30s/60s/2m/Always grace window) and lid-open rising-edge auto-connect (`A2DP`/`HEADSET` + L2CAP), Personalized Volume (`0x26`), Loud Sound Reduction (`0x33`), Persistent Notification quick mode actions, and Android Quick Settings Tile (`PixelPodsTileService`).
  - **M3:** Press & Hold ANC mode cycling (`0x1A`), Stem Volume Swipe (`0x25`), Press Speed (`0x17`), Hold Duration (`0x18`), Call Controls (`0x24`), Mic Selection (`0x01`), Tone Volume (`0x1F`), Charging Case Sounds (`0x31`), Rename AirPods, safe localized Find Buds chime (`FindBudsPlayer` with in-ear hearing protection), and per-cycle Low-Battery hysteresis alerts (`BatteryAlertEngine`).
  - **M4:** Case-Open translucent sheet (`CaseOpenSheetActivity` with optional `SYSTEM_ALERT_WINDOW` or heads-up notification fallback), Material 3 Glance Home Screen Widget (`PixelPodsWidget`), custom PixelPods Material You adaptive vector icon, emulator visual verification (Light, Dark, `1.3x` font scale), and `DESIGN.md`.
- **Excluded / Apple-Locked:** Head Gestures excluded by user choice; PPG Heart Rate sensor, clinical Hearing Test/Hearing Aid, U2 Precision Find My, LE Audio/LC3, firmware updates, and iCloud switching are hardware/crypto-locked to Apple devices.
- **Security & Footprint Constraints:** Zero `INTERNET`, zero `ACCESS_*_LOCATION`, zero telephony permissions; `neverForLocation` on `BLUETOOTH_SCAN`; `allowBackup="false"`; R8 minification + resource shrinking; no bloated icon/DI/network dependencies.

## Brand Commitments

App name **PixelPods**, package `com.pixelpods.app`; Material 3 UI design tailored for Android Pixel with custom adaptive vector icon (and Material You monochrome layer).

## Product Principles

1. Authentic Material 3 Pixel native — never iOS UI wearing an Android skin.
2. Strict least-privilege & offline by construction — only Bluetooth and companion surface permissions.
3. Hardware-verified protocol truth over guesswork — validate real `0x2720` BLE and `0x1001` AAP frames on device.
4. Lean footprint — minimal dependencies, R8 shrinking, and vector graphics.

## Accessibility & Inclusion

48×48 dp minimum touch targets, scalable `sp` typography verified at 1.3× font scale, tabular numerals (`tnum`) for battery and hex telemetry, system Remove Animations & predictive Back gesture support, and first-class Light and Dark schemes with ≥4.5:1 contrast.
