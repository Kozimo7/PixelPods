# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Stack

Native Android — Kotlin + Jetpack Compose + Material 3 (Dynamic Color / Expressive) + Glance Widgets (planned M4), Gradle 9.3.1, minSdk 35, targetSdk 36, rootless stock Pixel 10 Pro (Android 17).

## Users

Primary user is a Google Pixel 10 Pro owner on stock, unrooted Android 17 using Apple AirPods Pro 3 daily who wants native-grade AirPods control without ecosystem lock-in, root, or app bloat.

## Product Purpose

Deliver a fast, private, first-party-feeling Pixel companion for AirPods Pro 3 — accurate 1% L/R/Case battery tracking, full listening mode control (Off, Transparency, Adaptive, Active Noise Cancellation) working with one or both buds, acoustic intelligence (Conversation Awareness, Adaptive Audio, Personalized Volume, Loud Sound Reduction), in-ear auto-pause/resume with a configurable grace window, auto-connect on lid open, stem press and swipe customization, and native Pixel surfaces.

## Positioning

Rootless Classic L2CAP (`PSM 0x1001`) AAP + BLE Continuity (`0x004C` / `0x2720`) engine built cleanly with a capability-driven headphone model registry (AirPods Pro 3 flagship first, cleanly extensible to other AirPods and Android devices), strictly offline by construction (zero `INTERNET`, zero `LOCATION`, zero telephony permissions), and ultra-small APK footprint.

## Operating Context

Quick one-thumb interactions on a 6.3-inch 120Hz Pixel 10 Pro (often mid-commute, in varied ambient light, one-handed), backed by reliable Android 17 `CompanionDeviceManager` association and a `connectedDevice` foreground service.

## Capabilities and Constraints

- **M1 (Foundation & Live Hardware Spike):** CompanionDeviceManager association, BLE Continuity `0x004C`/`0x2720` parser, rootless Classic L2CAP `PSM 0x1001` AAP handshake/read-write engine, 1% L/R/Case battery & charging state, Off/Transparency/Adaptive/ANC switching, One-Bud ANC (`0x1B`), Conversation Awareness (`0x28`), Adaptive Noise Level (`0x2E`), Auto-Pause/Resume & Auto-Connect preferences persisted, and live Protocol Lab for hardware verification.
- **M2–M4 Planned:** Live in-ear auto-pause/resume media engine with configurable grace window (default 60s), auto-connect on lid open, Personalized Volume, Loud Sound Reduction, Persistent Notification, Quick Settings Tile, per-bud Press & Hold remapping (ANC modes), Swipe Volume toggle, Press Speed & Hold Duration, Call Controls, Mic selection, Tone Volume, Case Sounds, Rename AirPods, Play Sound chime, Case-open animated overlay sheet (with notification fallback), Material 3 Glance widget, and custom PixelPods adaptive app icon.
- **Excluded / Apple-Locked:** Head Gestures excluded by user choice; PPG Heart Rate sensor, clinical Hearing Test/Hearing Aid, U2 Precision Find My, LE Audio/LC3, firmware updates, and iCloud switching are hardware/crypto-locked to Apple devices.
- **Security & Footprint Constraints:** Zero `INTERNET`, zero `ACCESS_*_LOCATION`, zero telephony permissions; `neverForLocation` on `BLUETOOTH_SCAN`; `allowBackup="false"`; R8 minification + resource shrinking; no bloated icon/DI/network dependencies.

## Brand Commitments

App name **PixelPods**, package `com.pixelpods.app`; pinned Material 3 UI design tailored for Android Pixel; custom adaptive app icon planned in M4.

## Product Principles

1. Authentic Material 3 Pixel native — never iOS UI wearing an Android skin.
2. Strict least-privilege & offline by construction — only Bluetooth and companion surface permissions.
3. Hardware-verified protocol truth over guesswork — validate real `0x2720` BLE and `0x1001` AAP frames on device.
4. Lean footprint — minimal dependencies, R8 shrinking, and vector graphics.

## Accessibility & Inclusion

48×48 dp minimum touch targets, scalable `sp` typography verified at 1.3× font scale, tabular numerals (`tnum`) for battery and hex telemetry, system Remove Animations & predictive Back gesture support, and first-class Light and Dark schemes with ≥4.5:1 contrast.
