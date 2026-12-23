---
name: PixelPods
description: Rootless Material 3 Expressive companion for AirPods Pro 3 on Google Pixel
colors:
  cobalt-signal: "#1a5694"
  cobalt-glow: "#a3c9ff"
  cobalt-wash: "#d3e4ff"
  cobalt-ink: "#00315d"
  slate-secondary: "#526070"
  teal-charge: "#0d6b58"
  teal-charge-dark: "#84d6be"
  mist-ground: "#f6f9fc"
  obsidian-ground: "#101418"
  surface-low-light: "#f0f4f8"
  surface-low-dark: "#181c20"
  surface-high-dark: "#262a2f"
  ink-primary-light: "#181c20"
  ink-primary-dark: "#e0e3e8"
  ink-muted-dark: "#c3c7cf"
  alert-red-light: "#ba1a1a"
  alert-red-dark: "#ffb4ab"
typography:
  headline:
    fontFamily: "Roboto, sans-serif"
    fontSize: "24sp"
    fontWeight: 600
    lineHeight: "32sp"
    fontFeature: "tnum"
  title:
    fontFamily: "Roboto, sans-serif"
    fontSize: "20sp"
    fontWeight: 500
    lineHeight: "28sp"
  body:
    fontFamily: "Roboto, sans-serif"
    fontSize: "14sp"
    fontWeight: 400
    lineHeight: "20sp"
  label:
    fontFamily: "Roboto, sans-serif"
    fontSize: "12sp"
    fontWeight: 500
    lineHeight: "16sp"
    letterSpacing: "0.4sp"
    fontFeature: "tnum"
  telemetry:
    fontFamily: "monospace"
    fontSize: "12sp"
    fontWeight: 400
    lineHeight: "17sp"
    fontFeature: "tnum"
rounded:
  pill-inner: "18dp"
  container-sm: "20dp"
  container-lg: "24dp"
spacing:
  xs: "6dp"
  sm: "10dp"
  md: "16dp"
  lg: "20dp"
components:
  hardware-unit-tile:
    backgroundColor: "{colors.surface-low-dark}"
    textColor: "{colors.ink-primary-dark}"
    typography: "{typography.headline}"
    rounded: "{rounded.container-lg}"
    padding: "16dp 10dp"
  mode-pill-selected:
    backgroundColor: "{colors.cobalt-wash}"
    textColor: "{colors.cobalt-ink}"
    typography: "{typography.label}"
    rounded: "{rounded.pill-inner}"
    height: "64dp"
  list-container:
    backgroundColor: "{colors.surface-low-dark}"
    textColor: "{colors.ink-primary-dark}"
    typography: "{typography.body}"
    rounded: "{rounded.container-lg}"
    padding: "16dp"
---

# Design System: PixelPods

## Overview

**Creative North Star: "Pixel Acoustic Bench"**

PixelPods is an Operate-mode native Android companion for AirPods Pro 3 built exclusively in Material 3 and Dynamic Color (Material You). Every screen behaves like a first-party Google Pixel system surface: fast to scan in one hand, legible in bright sun or dark rooms, and grounded in native Android components rather than iOS-styled popups or decorative card grids.

**Key Characteristics:**
- Dynamic Color first on Android 15–17, paired with curated Slate-Cobalt Light and Dark fallbacks.
- Flat tonal surface layering (`surfaceContainerLow` / `surfaceContainerHigh`) instead of drop shadows.
- Tabular numerals (`tnum`) across all live percentages, timers, and raw BLE/AAP hex telemetry.
- Minimum 48×48 dp touch targets and full-row toggleable list items for reliable one-thumb operation.
- Zero popups and zero status-bar notifications: no floating overlay windows, heads-up sheets, or Restricted Settings prompts.

## Colors

The palette uses a restrained Slate-Cobalt neutral foundation with one primary accent for active mode selection and a dedicated Teal role for charging feedback.

### Primary
- **Cobalt Signal** (`cobalt-signal`, `cobalt-glow`, `cobalt-wash`, `cobalt-ink`): Carries active Listening Mode pills, primary setup CTAs, adaptive slider tracks, and switch thumbs.

### Secondary
- **Slate Secondary** (`slate-secondary`): Supports nearby BLE status text and subtle secondary containers before L2CAP connection completes.

### Tertiary
- **Teal Charge** (`teal-charge`, `teal-charge-dark`): Reserved strictly for active battery charging meters, charging bolt indicators, and confirmed `Connected` status labels.

### Neutral
- **Mineral Mist & Obsidian Ground** (`mist-ground`, `obsidian-ground`, `surface-low-light`, `surface-low-dark`, `surface-high-dark`, `ink-primary-light`, `ink-primary-dark`, `ink-muted-dark`): Provides first-class Light and Dark grounds plus tonal container steps without relying on borders.
- **Alert Red** (`alert-red-light`, `alert-red-dark`): Reserved for low-battery warnings (15% or lower while discharging) and transport errors.

### Named Rules
**The State-Only Accent Rule.** Saturated primary, tertiary, and error tones appear only where they communicate live hardware state (active ANC mode, charging, low battery, or error); inactive controls stay muted on tonal neutrals.

## Typography

**Display & Body Font:** Roboto (Android system sans-serif)
**Telemetry Font:** System Monospace (`MonospaceTelemetryStyle`)

**Character:** Compact, tabular, and workhorse-clear so live `1%` battery readouts and multi-line settings stay balanced at both `1.0x` and `1.3x` system font scale.

### Hierarchy
- **Headline** (SemiBold, 24sp, 32sp line-height, `tnum`): Large battery percentages in the three-column hardware hero (`--` or `84%`).
- **Title** (Medium, 14sp–20sp, 20sp–28sp line-height): App bar device name (`titleLarge`) and section headings (`titleMedium`).
- **Body** (Regular, 12sp–16sp, 16sp–24sp line-height): List item supporting copy, setup explanation, and Protocol Lab status rows.
- **Label** (Medium, 11sp–12sp, 16sp line-height, 0.4sp tracking, `tnum`): Listening Mode selector labels (auto-scaling down to 8sp when needed at `1.3x` scale), placement tags, and telemetry source indicators.
- **Telemetry** (Monospace Regular, 12sp, 17sp line-height, `tnum`): Raw BLE bytes `[5..8]`, Bluetooth addresses, and TX/RX packet hex logs.

### Named Rules
**The Zero-Eyebrow Rule.** Section titles stand alone without kickers, eyebrow tags, or numbered prefixes (`01 / 02`), relying strictly on spacing and weight hierarchy.

## Layout

Screens use a single vertical `LazyColumn` inside a Material 3 `Scaffold` with edge-to-edge `WindowInsets` (`navigationBars` applied into `contentPadding`, never clipping scroll areas or `SnackbarHost`). Horizontal screen margins stay at `16dp` with `16dp` vertical section rhythm and `10dp` horizontal gutters inside the 3-column hardware hero.

## Elevation & Depth

No drop shadows are used anywhere in the application. Depth is communicated purely through Material 3 tonal container steps (`surface` -> `surfaceContainerLow` -> `surfaceContainer` -> `surfaceContainerHigh`), plus standard Material 3 `ModalBottomSheet` scrims for transient sheets.

### Named Rules
**The Flat-Tonal Layering Rule.** Never nest rounded cards inside rounded cards; group related `ListItem` rows inside a single `24dp`-radius `surfaceContainerLow` container separated by subtle `0.5`-alpha `HorizontalDivider`s.

## Shapes

Containers use generous Material 3 Expressive rounding (`24dp` for grouped setting containers and hero tiles, `20dp` for inline Adaptive/connect banners, `18dp` for segmented Listening Mode pills) paired with crisp `1.8f`-stroke `24dp` custom vector icons (`PixelPodsIcons`).

## Components

### Hardware Unit Tile (`PodsHeroSection`)
Three equal-width `24dp`-rounded tonal columns (`Left`, `Right`, `Case`) merging TalkBack descendants cleanly, each containing a `34dp` hardware silhouette (case icon dynamically reflects Open/Closed × Empty/L/R/L & R occupancy), tabular `%` readout, `6dp` animated progress bar, and placement label (`In ear`, `In case`, `Out`, `Open · L & R`, `Closed · L in`, `Empty`).

### Segmented Mode Selector (`ListeningModeBar`)
Four-segment `24dp`-rounded bar (`Off`, `Transparent`, `Adaptive`, `ANC`) using `selectableGroup()` + `selectable(Role.RadioButton)`, `minHeight = 64dp`, `180ms` color transitions, haptic tick feedback, and `TextAutoSize.StepBased(8sp..12sp)` so labels never ellipsize at `1.3x` font scale.

### Settings Rows (`ListItem`)
Full-row `.toggleable(Role.Switch)` rows inside shared `24dp` tonal containers with `Switch(onCheckedChange = null)` so the entire row acts as a single 48dp+ touch target.

### Chips & Dialogs
Material 3 `FilterChip` and `AssistChip` inside `FlowRow` (`8dp` gap) for Press & Hold cycling, Press Speed, Hold Duration, Microphone selection, Auto-Resume grace window, and Protocol Lab probes; `AlertDialog` reserved exclusively for renaming AirPods.

## Do's and Don'ts

### Do:
- **Do** validate every screen in Light mode, Dark mode, and `1.3x` system font scale on Android 35+ hardware/emulator.
- **Do** sync system bar contrast dynamically via `enableEdgeToEdge(statusBarStyle = ..., navigationBarStyle = ...)` when theme changes.
- **Do** redact Bluetooth MAC addresses in release UI using `BluetoothPermissions.redactAddress`.

### Don't:
- **Don't** import `material-icons-extended`; author compact `24dp` vector paths in `PixelPodsIcons.kt`.
- **Don't** nest rounded surfaces inside another rounded card.
- **Don't** clip `LazyColumn` or `SnackbarHost` above navigation bars by misapplying `WindowInsets(0, 0, 0, 0)` on screens with snackbars.
