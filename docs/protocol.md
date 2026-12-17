# AirPods BLE Continuity & Classic AAP Protocol Reference

Ground truth verified against [BleContinuityParser.kt](file:///d:/Coding/Projects/OpenPods/app/src/main/java/com/pixelpods/app/protocol/BleContinuityParser.kt), [AapPackets.kt](file:///d:/Coding/Projects/OpenPods/app/src/main/java/com/pixelpods/app/protocol/AapPackets.kt), and [HeadphoneModel.kt](file:///d:/Coding/Projects/OpenPods/app/src/main/java/com/pixelpods/app/model/HeadphoneModel.kt).

## 1. BLE Continuity Proximity Pairing (`0x004C`)
- Manufacturer ID: `0x004C` (Apple)
- Payload prefix: `0x07 0x19` (`MIN_PAYLOAD_SIZE = 27` bytes)
- Model IDs (`bytes[3..4]`, big-endian / byte-swapped variants):
  - `0x2720` / `0x2027` — AirPods Pro 3
  - `0x2420` / `0x2024` — AirPods Pro 2 (USB-C)
  - `0x1420` / `0x2014` — AirPods Pro 2 (Lightning)
  - `0x0E20` / `0x200E` — AirPods Pro (1st gen)
- Status & Telemetry Offsets:
  - `bytes[5]`: orientation & in-ear bits — `isFlipped = (status & 0x20) == 0`, primary in-ear `0x02`, secondary in-ear `0x08`
  - `bytes[6]`: buds battery nibbles (`0..10` => `nibble * 10%`, `>10` => unavailable) — high nibble primary, low nibble secondary
  - `bytes[7]`: high nibble charge flags (primary `0x01`, secondary `0x02`, case `0x04`); low nibble case battery (`0..10`)
  - `bytes[8]`: lid state & rolling counter — lid closed bit `0x08` (`lidOpen = (lidByte & 0x08) == 0`), counter bits `0x07`

## 2. Classic BR/EDR L2CAP AAP (`PSM 0x1001`)
- Common frame header: `04 00 04 00`
- Session startup sequence:
  1. Handshake (`TX`): `00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00` (expects `01 00 04 00 ...` ack)
  2. Enable features (`TX`): `04 00 04 00 4D 00 FF 00 00 00 00 00 00 00`
  3. Request notifications (`TX`): `04 00 04 00 0F 00 FF FF FF FF`

### Outbound Control Commands (`04 00 04 00 09 00 <subOpcode> <data1> <data2> 00 00`)
| Sub-opcode | Setting | Values (`data1` / `data2`) |
| --- | --- | --- |
| `0x01` | Microphone selection | `MicMode.aapByte` (Auto / Left / Right) |
| `0x0D` | Listening mode | `ListeningMode.aapByte` (Off / ANC / Transparency / Adaptive) |
| `0x17` | Press speed | `PressSpeed.aapByte` |
| `0x18` | Press & hold duration | `HoldDuration.aapByte` |
| `0x1A` | Press & hold ANC cycle mask | Bitmask: `0x01` Off, `0x02` ANC, `0x04` Transparency, `0x08` Adaptive |
| `0x1B` | ANC with One AirPod | `0x01` on / `0x02` off |
| `0x1F` | Tone volume | `15..100` (`MIN_TONE_VOLUME = 15`) |
| `0x24` | Call controls | `muteAction.aapByte`, `endAction.aapByte` |
| `0x25` | Stem swipe volume | `0x01` on / `0x02` off |
| `0x26` | Personalized Volume | `0x01` on / `0x02` off |
| `0x28` | Conversation Awareness | `0x01` on / `0x02` off |
| `0x2E` | Adaptive Audio level | `0..100` |
| `0x31` | Charging case sounds | `0x01` on / `0x02` off |
| `0x33` | Loud Sound Reduction | `0x01` on / `0x02` off |
| `0x34` | Allow Off listening mode | `0x01` on / `0x02` off |

- Rename AirPods (`TX`): `04 00 04 00 1A 00 01 <utf8Len>` + UTF-8 bytes (`MAX_RENAME_UTF8_BYTES = 32`).

### Inbound Frames (`04 00 04 00 <opcode> 00 ...`)
- `0x04` Battery: `frame[6]` block count, 5-byte blocks (`0x02` Right, `0x04` Left, `0x08` Case; level at `+2`, charging=`0x01`/disconnected=`0x04` at `+3`).
- `0x06` Ear detection: `frame[6]` primary, `frame[7]` secondary (`0x00` In Ear, `0x01` Out of Ear, `0x02` In Case).
- `0x08` Primary pod: `0x00`/`0x04` Left primary, `0x01`/`0x02` Right primary.
- `0x09` Control echo: parsed identically by sub-opcode.
- `0x1D` Metadata: ASCII strings extracted from payload (`frame[6..]`).

## 3. Pixel 10 Pro Hardware Verification Checklist
Use **Protocol Lab** when paired with real AirPods Pro 3 to confirm:
- [ ] `BleContinuityParser` `0x2720` offsets match real L/R/Case telemetry and `isFlipped` bit (`0x20`).
- [ ] L2CAP `createInsecureL2capSocket(0x1001)` connects cleanly without fallback errors on Android 17.
- [ ] Inbound `0x04` (battery), `0x06` (ear detection), and `0x08` (primary pod) update Home state accurately during single-bud removal.
- [ ] Sub-opcodes `0x26` (Personalized Volume), `0x31` (Case Sounds), and `0x33` (Loud Sound Reduction) echo `0x09` acknowledgements on AirPods Pro 3.
