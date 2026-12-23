# AirPods BLE Continuity & Classic AAP Protocol Reference

Ground truth verified against [BleContinuityParser.kt](../app/src/main/java/com/pixelpods/app/protocol/BleContinuityParser.kt), [ProximityCrypto.kt](../app/src/main/java/com/pixelpods/app/protocol/ProximityCrypto.kt), [AapPackets.kt](../app/src/main/java/com/pixelpods/app/protocol/AapPackets.kt), [PodsState.kt](../app/src/main/java/com/pixelpods/app/model/PodsState.kt), and [HeadphoneModel.kt](../app/src/main/java/com/pixelpods/app/model/HeadphoneModel.kt).

## 1. BLE Continuity Proximity Pairing (`0x004C`)
- Manufacturer ID: `0x004C` (Apple)
- Payload TLV: `0x07 0x19` (`MIN_PAYLOAD_SIZE = 27` bytes; parser checks offset 0 first and falls back to Continuity TLV scanning when preceded by another Continuity message).
- Model IDs (`bytes[3..4]`, big-endian / byte-swapped variants; also resolved from AAP `0x1D` metadata `Axxxx` model numbers):
  - `0x2720` / `0x2027` (`A3064`, `A3063`, `A3065`) — AirPods Pro 3
  - `0x2420` / `0x2024` (`A2968`, `A3047`, `A3048`, `A3049`) — AirPods Pro 2 (USB-C)
  - `0x1420` / `0x2014` (`A2698`, `A2699`, `A2700`, `A2931`) — AirPods Pro 2 (Lightning)
  - `0x0E20` / `0x200E` (`A2084`, `A2083`, `A2190`) — AirPods Pro (1st gen)
  - `0x1B20` / `0x201B` (`A3056`, `A3055`, `A3057`, `A3059`) — AirPods 4 (ANC)
  - `0x1920` / `0x2019` (`A3053`, `A3050`, `A3054`, `A3058`) — AirPods 4
  - `0x1320` / `0x2013` (`A2564`, `A2565`, `A2566`, `A2897`) — AirPods 3
- Status & Telemetry Offsets (`frame[5..8]`):
  - `frame[5]` (status bitfield):
    - `0x40` (`isThisPodInTheCase`): broadcasting pod is inside the case
    - `0x20` (`MASK_ORIENTATION_NORMAL`): `isFlipped = (status & 0x20) == 0`
    - `0x10` (`isOnePodInCase`): one pod is inside the case
    - `0x08` (`MASK_SECONDARY_IN_EAR`): secondary pod in-ear flag
    - `0x04` (`areBothPodsInCase`): both pods are inside the case
    - `0x02` (`MASK_PRIMARY_IN_EAR`): primary pod in-ear flag
    - In-ear L/R assignment uses `xorFactor = isFlipped xor isThisPodInTheCase` (when `xorFactor` is true, Left reads `0x08` and Right reads `0x02`; otherwise Left reads `0x02` and Right reads `0x08`).
  - `frame[6]` (buds battery nibbles, `0..10` => `nibble * 10%`, `> 10` => unavailable):
    - When `!isFlipped` (Left primary): **lower nibble** (`& 0x0F`) = Left, **upper nibble** (`>>> 4`) = Right.
    - When `isFlipped` (Right primary): nibbles swap (**upper** = Left, **lower** = Right).
  - `frame[7]`: high nibble charge flags (primary `0x01`, secondary `0x02`, case `0x04`, L/R swapped on `isFlipped`); low nibble case battery (`0..10`).
  - `frame[8]` (`CaseLidState` & rolling counter):
    - Case context exists when `isThisPodInTheCase || isOnePodInCase || areBothPodsInCase`; otherwise `CaseLidState.NOT_IN_CASE` (`"Empty"`).
    - Lid bit reliability requires `isThisPodInTheCase || areBothPodsInCase` (a bit-4-only frame from an out-of-case pod carries a stale lid byte that can falsely decode as open, so PixelPods reports `CaseLidState.UNKNOWN` (`"--"`)).
    - When reliable: `(lidByte & 0x08) == 0` => `CaseLidState.OPEN` (`"Lid open"`), else `CaseLidState.CLOSED` (`"Closed"`).
    - Rolling lid counter: `lidByte & 0x07`.
- Proximity Crypto (`ProximityCrypto.kt`):
  - **RPA Owner Verification (`ah(IRK, prand)`):** Bluetooth Core Spec Vol 3 Part H Section 2.2.2 AES-128-ECB over `13 zero bytes || prand[0..2]` compared against RPA `hash[3..5]` (requiring top 2 bits of `b0 == 0b01`). Wire-order `IRK` from AAP `0x31` type `0x01` is little-endian and reversed to MSB-first before AES-128.
  - **Encrypted Continuity Tail (`BLE 1%`):** Trailing 16 bytes (`frame[11..26]`) decrypted with AES-128-ECB/NoPadding using `ENC_KEY` (AAP `0x31` type `0x04`, used directly without byte reversal). Decrypted bytes `[1]`/`[2]` (swapped on `isFlipped`) and `[3]` (case) encode `0xFF` = unavailable, bit 7 = charging, bits `6..0` = exact `0..100%` (`TelemetrySource.BLE_EXACT`, falling back to `BLE_COARSE` per field).

## 2. Classic BR/EDR L2CAP AAP (`PSM 0x1001`)
- Common frame header: `04 00 04 00`
- Session startup sequence:
  1. Handshake (`TX`): `00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00` (expects `01 00 04 00 ...` ack)
  2. Enable features (`TX`): `04 00 04 00 4D 00 FF 00 00 00 00 00 00 00`
  3. Request notifications (`TX`): `04 00 04 00 0F 00 FF FF FF FF`
  4. Request proximity keys (`TX`, sent once when `!hasProximityKeys`): `04 00 04 00 30 00 05 00`

### Outbound Control Commands (`04 00 04 00 09 00 <subOpcode> <data1> <data2> 00 00`)
| Sub-opcode | Setting | Values (`data1` / `data2`) |
| --- | --- | --- |
| `0x01` | Microphone selection | `MicMode.aapByte` (Auto / Left / Right) |
| `0x0D` | Listening mode | `ListeningMode.aapByte` (Off / ANC / Transparency / Adaptive) |
| `0x17` | Press speed | `PressSpeed.aapByte` |
| `0x18` | Press & hold duration | `HoldDuration.aapByte` |
| `0x1A` | Press & hold ANC cycle mask | Bitmask: `0x01` Off, `0x02` ANC, `0x04` Transparency, `0x08` Adaptive |
| `0x1B` | ANC with One AirPod | `0x01` on / `0x02` off |
| `0x1F` | Tone volume | Dual-byte `[clamped, clamped]`, `15..100` (`MIN_TONE_VOLUME = 15`) |
| `0x24` | Call controls | `muteAction.aapByte`, `endAction.aapByte` (`0x02` single press, `0x03` double press; inbound echo also accepts `0x00` as single-press mute) |
| `0x25` | Stem swipe volume | `0x01` on / `0x02` off |
| `0x26` | Personalized Volume | `0x01` on / `0x02` off |
| `0x28` | Conversation Awareness | `0x01` on / `0x02` off |
| `0x2E` | Adaptive Audio level | `0..100` |
| `0x31` | Charging case sounds | `0x01` on / `0x02` off |
| `0x33` | Loud Sound Reduction | `0x01` on / `0x02` off |
| `0x34` | Allow Off listening mode | `0x01` on / `0x02` off (also parsed on inbound `0x09` echo as `AllowOffUpdate`) |

- Rename AirPods (`TX`): `04 00 04 00 1A 00 01 <utf8Len>` + UTF-8 bytes (`MAX_RENAME_UTF8_BYTES = 32`).
- Hardware 3-Band EQ (`TX` / `RX`, opcode `0x63`, AirPods Pro 3 firmware `9A+`): `04 00 04 00 63 00 05 00 01 <state> <low> <mid> <high>` where `<state>` is `0x02` (ON) or `0x01` (OFF), and `<low>`, `<mid>`, `<high>` are `0..100` (`50` = neutral).

### Inbound Frames (`04 00 04 00 <opcode> 00 ...`)
- `0x04` Battery: `frame[6]` block count, 5-byte blocks (`0x02` Right, `0x04` Left, `0x08` Case; level at `+2`, status at `+3`: `0x01` Charging, `0x05` Charging Optimized, `0x04` Disconnected). Readings are treated as unavailable only when `rawLevel > 100 || (rawStatus == 0x04 && rawLevel == 0)`; valid `1..100` levels with status `0x04` are preserved.
- `0x06` Ear detection: `frame[6]` primary, `frame[7]` secondary (`0x00` In Ear, `0x01` Out of Ear, `0x02` In Case, `0x03` Disconnected / `"Offline"`). `PodsSessionEngine` refines `DISCONNECTED` to `IN_CASE` when the bud is charging or the case lid is `OPEN`/`CLOSED`, and caches raw primary/secondary placements for live re-resolution on `0x08` or `swapLeftRightTelemetry` changes.
- `0x08` Primary pod: on 10+ byte frames (requiring `frame[7] == 0x00` and `frame[8] in 0x00..0x01`), `frame[6] == 0x01` is Left primary and `0x02` is Right primary; compact 7..9-byte frames also accept `0x01`/`0x04` for Left and `0x02` for Right. `PodsSessionEngine` flags `hasLrMismatchHint` if charging and in-ear states contradict, and exposes a live `swapLeftRightTelemetry` override in Protocol Lab.
- `0x09` Control echo: parsed identically by sub-opcode (including `0x24` `0x00` single-press mute and `0x34` `AllowOffUpdate`).
- `0x1D` Metadata: ASCII strings extracted from payload (`frame[6..]`), used to refine `HeadphoneModel` via Apple `Axxxx` model numbers.
- `0x31` Proximity Keys: `frame[6]` key count followed by TLV records (`uint16 LE` keyType, `uint16 LE` keyLen, bytes): type `0x01` (16 B) = `IRK`, type `0x04` (16 B) = `ENC_KEY`. Stored privately and never logged in hex.
- `0x63` Hardware 3-Band EQ echo (`CustomEqUpdate`): requires `frame.size >= 13`, `frame[8] == 0x01`, `frame[9] in {0x01=Off, 0x02=On}`, and `frame[10..12]` (`0..100`) for `low`, `mid`, `high`.

## 3. Scanning, Overlay, Equalizer & Service Lifecycle
- **Screen-Aware BLE Scanning:** `PixelPodsService` keeps BLE Continuity scanning active while the screen is interactive (even while AAP L2CAP is connected) using an 8-second `SCAN_MODE_BALANCED` burst stepped down to `SCAN_MODE_LOW_POWER`, and stops scanning immediately on `ACTION_SCREEN_OFF`.
- **Connected-Only FGS + Hardware-Offloaded Idle Watch:** After disconnect (when the app and floating overlay are not active), `PixelPodsService` hands off Continuity filtering (`0x004C` + `0x07 0x19` prefix mask) to `BluetoothLeScanner.startScan(..., PendingIntent)` targeting `BleScanReceiver` (`com.pixelpods.app.action.BLE_SCAN_RESULT`) and stops itself cleanly. This hardware-filtered low-power `PendingIntent` scan remains armed across screen-off disconnect so lid-open detection still recovers after pocket disconnects; `BleScanReceiver` short-circuits immediately while the screen is off unless `autoConnectOnLidOpen` is enabled.
- **Floating Case-Open Overlay & Android 15–17 Restricted Settings:** `CaseOpenOverlayController` renders a native Material 3 `WindowManager` overlay (`TYPE_APPLICATION_OVERLAY`) when `SYSTEM_ALERT_WINDOW` is granted, auto-dismissing on case close or inactivity and falling back to a heads-up notification (`CaseOpenSheetActivity`) otherwise. For sideloaded installs on Android 15–17 where Android blocks the overlay toggle behind Restricted Settings, Home and the Automation sheet provide a direct 2-step guide (`Open App Info` → `⋮` → `Allow restricted settings` → `Allow overlay`).
- **10-Band Equalizer (`EqEngine.kt` + `DynamicsProcessing`):** Pure-Kotlin `EqEngine` manages 10 ISO octave bands (`31..16000 Hz`, upper cutoffs `44..20000 Hz`), auto-preamp headroom (`-max(0, peak)` clamped to `-12..0 dB`), soft anti-clipping limiter, 6 built-in + up to 32 custom presets, and AutoEQ/Wavelet `GraphicEQ:` log10-frequency resampling. The audio controller attaches in Auto Hybrid mode (global output mix + active media sessions) and automatically bypasses when AirPods disconnect if `onlyWhenAirPodsConnected` is enabled.

## 4. Pixel 10 Pro Hardware Verification Checklist
Use **Protocol Lab** when paired with real AirPods Pro 3 to confirm:
- [ ] `BleContinuityParser` `0x2720` offsets match real L/R/Case telemetry, `isFlipped` (`0x20`), `isThisPodInTheCase` (`0x40`), and `CaseLidState` (`Lid open` / `Closed` / `Empty`).
- [ ] `0x30` / `0x31` Proximity Keys populate `IRK` + `ENC_KEY` (`Proximity Keys: Active (Verified)`) and unlock `BLE 1%` telemetry.
- [ ] L2CAP `createInsecureL2capSocket(0x1001)` connects cleanly without fallback errors on Android 17.
- [ ] Inbound `0x04` (battery incl. `0x05` Charging Optimized), `0x06` (ear detection incl. `0x03` Offline), and `0x08` (primary pod `0x01`=Left / `0x02`=Right) update Home state accurately during single-bud removal without triggering `hasLrMismatchHint`.
- [ ] Sub-opcodes `0x1F` (dual-byte Tone Volume), `0x24` (`0x00` mute echo), `0x26` (Personalized Volume), `0x31` (Case Sounds), `0x33` (Loud Sound Reduction), `0x34` (Allow Off), and opcode `0x63` (Hardware 3-Band EQ on firmware `9A+`) echo acknowledgements on AirPods Pro 3.
