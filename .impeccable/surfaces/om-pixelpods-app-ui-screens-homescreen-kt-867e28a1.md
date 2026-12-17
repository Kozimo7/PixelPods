---
version: 1
slug: "om-pixelpods-app-ui-screens-homescreen-kt-867e28a1"
primary_target: "app/src/main/java/com/pixelpods/app/ui/screens/HomeScreen.kt"
related_targets: []
---

# Surface Brief: PixelPods Home Hub

- **Mode:** Operate (native Android, code-led)
- **Audience & Job:** Pixel 10 Pro user on stock Android 17 glancing at L/R/Case battery, switching AirPods Pro 3 listening modes (Off / Transparency / Adaptive / ANC) with 1 or 2 buds, toggling acoustic features, and accessing Protocol Lab.
- **Constraints:** Authentic Material 3 Dynamic Color (Light + Dark), edge-to-edge insets, 48x48 dp touch targets, sp typography + tabular numerals (`tnum`), zero iOS controls, zero eyebrows/kickers, zero nested cards.

## Direction contract

- **THESIS:** A single-screen Pixel-native audio companion hub that puts live L/R/Case hardware state and instant 4-way listening mode switching at thumb reach, refusing the generic dashboard-of-cards template and iOS-skinned bottom sheets.
- **OWN-WORLD:** Material You Dynamic Color (defaulting to crisp Pixel slate-cobalt in dark and cool mineral mist in light), tonal surface containers (`surfaceContainerLow` / `surfaceContainerHigh`), tabular monospace/sans numerals (`tnum`), and fine hairline vector hardware silhouettes.
- **STORY:** The user opens PixelPods, immediately confirms whether Left, Right, and MagSafe Case are connected and charging to 1% precision, switches between Off, Transparency, Adaptive, and ANC in one tap (or tunes Adaptive noise level inline), and drills into Auto Play/Pause or Protocol Lab without hunting through tabs.
- **FIRST VIEWPORT:** Compact Material 3 `TopAppBar` (connected device name + connection status pill + Protocol Lab icon button) above a balanced 3-column architectural hardware hero (`Left`, `Right`, `Case` vector silhouettes, placement pill, tabular `1%` battery readout, and tonal charge meter), followed immediately by the 4-way `ListeningModeBar` (`Off`, `Transparency`, `Adaptive`, `ANC`) and quick acoustic toggles.
- **FORM:** Single scrollable Pixel-native companion hub with focused drill-down screens; seed: none (pinned) — "material 3 ui design for the android pixel", "Single scrollable Pixel-native companion hub", "keep it cool and clean, grounded in design rules".
- **FINISH:** unreviewed and undocumented is unfinished; this build ends with the finish review, the verdict, DESIGN.md, and every shipping raster carrying its provenance
