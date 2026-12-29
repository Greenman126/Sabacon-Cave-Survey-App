# Instruments

The app works with the BRIC4, the DistoX (X310, over classic Bluetooth), the Cavway X1 and
the Shetland Attack Pony (SAP5 and SAP6). Everything instrument-specific sits behind one
interface, so shot entry, storage and Survex never see packets or Bluetooth.

| Instrument | Bluetooth | Found by | Written from |
|---|---|---|---|
| BRIC4 | LE | name `BRIC4_…`, or its 58d0 service | the BRIC4 wire format below |
| DistoX X310 (DistoX2), A3 DistoX | classic (serial port) | name `DistoX…`, among paired devices and in a classic search | Beat Heeb's "Inside DistoX2", the communication section |
| Cavway X1 | LE (Nordic UART service) | name `Cavway…` or `CVWY…` | the maker's "Cavway X1 Communication Protocol" v1.1 ([Cavwaydocs](https://github.com/tswcmpass/Cavwaydocs)) |
| SAP5 | LE (Nordic UART service) | name `Shetland_…` | the SAP5's open firmware ([furbrain/SAP5](https://github.com/furbrain/SAP5): `firmware/measure.c`, `bt_code/`) |
| SAP6 | LE (its own survey service) | name `SAP6_…`, or its 137c4435 service | the caveble library the SAP6 runs ([CircuitPython_CaveBLE](https://github.com/furbrain/CircuitPython_CaveBLE)) |

Not yet: the DistoX BLE (the BLE board fitted into a Leica X310). Its maker's protocol PDF is
attached to [CaveSurvey issue 185](https://github.com/lz1asl/CaveSurvey/issues/185) but
couldn't be read while this was written, and the app's rule is to work from published
protocols only, not from other apps' code. Calibration is left out for every instrument:
the DistoX and Cavway are calibrated as before (the Cavway calibrates itself on the device),
the SAPs calibrate themselves, and readings don't need it.

## How the pieces fit

| Piece | Where | What it does |
|---|---|---|
| `InstrumentReading`, `InstrumentDriver`, `InstrumentHost` | `lib/instrument/.../instrument/Instrument.kt` | The common interface. A driver turns packets into readings; the host saves them. |
| `GattLink` | `lib/instrument/.../instrument/GattLink.kt` | A Bluetooth Low Energy link, shared by every BLE instrument. |
| `ByteLink` | `lib/instrument/.../instrument/ByteLink.kt` | A classic Bluetooth serial link (a stream of bytes), for the DistoX. |
| `AndroidBleLink` | `app/.../instrument/AndroidBleLink.kt` | The Android version: one operation at a time, time limits, notifications or indications as the device offers, and a bigger MTU on request (the Cavway). |
| `AndroidRfcommLink` | `app/.../instrument/AndroidRfcommLink.kt` | The Android serial link: an RFCOMM socket on the Serial Port Profile. |
| `PacketDriver` | `lib/instrument/.../instrument/PacketDriver.kt` | What the DistoX, Cavway and SAP drivers share: reconnecting, and acknowledging a reading only once it is on disk. |
| `DistoX`, `DistoXDriver` | `lib/instrument/.../instrument/DistoX.kt` | The DistoX protocol and driver. |
| `Cavway`, `CavwayAssembler`, `CavwayDriver` | `lib/instrument/.../instrument/Cavway.kt` | The Cavway protocol, putting its 64-byte records together, and the driver. |
| `Sap`, `Sap5Driver`, `Sap6Driver` | `lib/instrument/.../instrument/Sap.kt` | The SAP5 and SAP6 protocols and drivers. |
| `Bric4`, `Bric4Assembler`, `Bric4Driver` | `lib/instrument/.../instrument/` | The BRIC4 protocol, packet assembly, connecting, reconnecting and catching up from its memory. |
| `InstrumentRegistry` | `lib/instrument/.../instrument/InstrumentRegistry.kt` | Picks the driver from the advertised name or service, and says which use classic Bluetooth. |
| `LiveShots`, `SurveyInstrumentHost` | `lib/live-shots/.../live/LiveShots.kt` | Names stations and makes legs; saves into the open survey. |
| `InstrumentLedger` | `lib/live-shots/.../live/InstrumentLedger.kt` | Which survey each instrument last sent readings into. |
| `SimulatedBric4` | `lib/instrument/.../instrument/SimulatedBric4.kt` | A pretend BRIC4 for the tests and for trying the screens (debug builds list it as "Practice BRIC4"). |
| `InstrumentController`, `InstrumentButton` | `app/.../instrument/` | Finding, permissions and connecting; the instrument button at the top of the shot list (green dot connected, red not). A tap opens connecting; a long press also shows the remote Shot, Scan, Laser and Get missed buttons, each live only where the instrument has it. One search finds every kind: a BLE search, plus the paired DistoXs and a classic search. |

The interface uses callbacks on one driver thread rather than Kotlin coroutines, so the core
stays free of libraries and every test runs on any computer.

## Told without looking

Once a reading is on disk the app buzzes and sounds, so nobody has to look at the screen: one short
for a shot, a short and a long one (two rising notes) when it completes a leg, and several low ones
when a reading arrived but couldn't be saved yet. A reading the survey already had says nothing, and
shots sent all at once from the instrument's memory give one cue, not a dozen (`CueGate`). Both are
switched on the sheet the instrument button opens, and both start on. The buzz goes out as an alarm,
since Android drops an ordinary one from an app that isn't on the screen; the sound is at the media volume.
Code: `ShotCue` in `lib/live-shots`, `ShotAlert` in the app. It runs on its own thread after the save,
so it can't hold up or lose a shot. How well it is felt through a case and gloves needs a real try.

## With the screen off

While an instrument is linked the app shows a quiet notification with the last shot on it, and Android
then leaves it running with the screen off or another app in front (`InstrumentService`, a foreground service of the
connected device kind). It keeps the processor awake while the instrument is connected, and for 20
minutes after it goes out of range, so a shot reaches the disk and the link is tried again. That uses
some battery: how much has to be measured on a real tablet. **Go on with the screen off** on the instrument
sheet switches it off. The service saves nothing itself; the driver and the survey work as they do without it.

If the app's window is swiped away while an instrument is linked, opening it again comes back to the
open survey. Starting over would open its files a second time while shots still go into the first.

To try it without an instrument, connect the Practice BRIC4 and press **Practice leg in 8 seconds**,
then turn the screen off and wait for the buzz.

## The BRIC4 protocol

The app's own code (`Bric4Protocol.kt`), written from the BRIC4's wire format below. The
tests in `Bric4ProtocolTest` check it against packets written out by hand from this table.
Numbers are little-endian.

| Characteristic | Use |
|---|---|
| 58d0 / 58d1 | Primary measurement: time (8 bytes: year, month, day, hour, minute, second, hundredths), distance, azimuth, clino as floats |
| 58d0 / 58d2 | Metadata: shot number, dip, roll, temperature, samples, type (0 shot, 1 scan) |
| 58d0 / 58d3 | Errors: two slots of code and values |
| 58d0 / 58d4 | Write a time here (8 time bytes then four `0` characters) and the BRIC4 sends again every measurement after it |
| 58e0 / 58e1 | Text commands: `shot`, `scan`, `laser`, `power off`, `clear memory` |

The app never sends `clear memory`: the memory is the backup for missed shots.

Each measurement arrives as primary, metadata and error packets. A repeat of the same primary
packet is ignored. A laser failure (codes 7 to 13) or a zero distance is not stored; the
screen says the shot failed. Sensor warnings (codes 1 to 6, 14, 15) are stored with the
reading, as a comment such as "BRIC4 warning: magnetometers disagree".

## The DistoX protocol

From Beat Heeb's "Inside DistoX2". The link is classic Bluetooth's Serial Port Profile
(`00001101-…`); a DistoX2 pairs with the PIN 0000. Every packet is 8 bytes, little-endian.
Byte 0 holds the type in bits 0 to 5 and a sequence bit in bit 7, which flips for each new
packet.

| Type | Bytes |
|---|---|
| 1, measurement | byte 0 bit 6 is distance bit 16; 1–2 distance; 3–4 declination (azimuth); 5–6 inclination; 7 roll, high byte |
| 4, vector | 1–2 gravity size; 3–4 magnetic size; 5–6 dip; 7 roll, low byte. Sent after each measurement on the X310 |
| 2 and 3, calibration | gravity, then magnetic sensor values, and the calibration shot's number |
| 0x38, memory reply | answer to a memory read (the app makes none) |

Angles are a full turn in 65536: declination 0 north, 0x4000 east; inclination 0x4000 up,
0xC000 down. The distance is millimetres up to 100 m; above that the count is centimetres
past 100 m (100001 is 100.01 m, 110000 is 200 m).

The DistoX sends each packet again every 5 seconds until it is acknowledged with one byte:
the packet's sequence bit, then 1010101 (0x55). The app acknowledges a measurement once it
is on disk, and vector and calibration packets straight away. Only the measurement is stored
(roll from its high byte, to 1.4°). Commands: 0x38 take a shot, 0x36 laser on, 0x34 power
off (0x36 and 0x38 need firmware 2.3 or later). The DistoX has no scan shots.

## The Cavway protocol

From the maker's "Cavway X1 Communication Protocol" v1.1. The Cavway offers the Nordic UART
service (`6e400001-…`): the app writes to `…0002` and turns on notifications on `…0003`. The
app asks for a 247-byte MTU, and puts records together from any notification size.

Each shot is a 64-byte record, sent again until acknowledged. Byte 0 is 0x01 for a shot, leg or
scan point and 0x02 for a calibration sample. Byte 1 holds the flags, active low: bit 7 leg,
bit 6 scan, bit 5 first point of a scan, bits 3–1 the mark (0 Feature, 1 Ridge, 2 Backsight,
3 Generic, 7 none), bit 0 calibration. Bytes 2–4 are the distance in millimetres (byte 2 bits
23–16, byte 3 bits 7–0, byte 4 bits 15–8); 5–6 azimuth, 7–8 inclination (signed), 9–10 roll,
15–16 dip, all a full turn in 65536. Byte 45 holds accuracy warnings, active low: bit 7 the
two gravity sensors disagree, 6 the magnetic sensors, 5 dip, 4 the direction.

The app's requests are framed as `data:`, a length byte, the payload, then CR LF. The
acknowledgement's payload is the record's flags byte with 0x55 set in; the app sends it once
the shot is on disk (calibration samples straight away, not stored). Commands: 0x36 laser on,
0x38 take a shot (the app turns the laser on first, half a second before), 0x34 power off.

Scan points become scan shots (splays). A mark goes into the shot's comment ("Backsight"),
and warnings as "Cavway warning: …". The Cavway's own leg flag is not used: the app makes legs
from three agreeing shots, as for every instrument.

## The SAP protocols

**SAP5** (its firmware's `make_bt_packet`): a Bluetooth module with the Nordic UART service
and a PIN of 000000. It notifies DistoX-style 8-byte measurement packets on `…0002`: byte 0 is
the sequence bit, a "long" bit and type 1; 1–2 the distance in millimetres; 3–4 compass and
5–6 clino as degrees × 32768 / 180. The firmware sets the long bit for anything over 32.767 m
while the low 16 bits already hold it, so the app reads the long bit as 65536 only when the low
16 bits are under 32768. Roll is not sent. There is no acknowledgement: a shot taken while the
link is down is never sent, and the app can send nothing to it.

**SAP6** (the caveble library): service `137c4435-8a64-4bcb-93f1-3792c6bdc965`, with a leg
characteristic `…c968` (notify) and a command characteristic `…c967` (write). Each leg is 17
bytes: a sequence byte, then azimuth, inclination, roll (degrees) and distance (metres) as
little-endian floats. The SAP6 sends a leg again every 5 seconds until it gets ACK0 (0x55) for
sequence 0 or ACK1 (0x56) for 1, and keeps up to 20 legs while the link is down. Commands:
0x38 take a shot, 0x36 laser on, 0x34 power off. The SAP6 reads the command characteristic
about every 100 ms and only sees the newest value, so the app spaces its writes 250 ms apart.

## Readings sent again

The DistoX, Cavway and SAP6 keep a reading until it is acknowledged, so their safety net is
simple: the app acknowledges a reading only once it is synced to `shots.log`. If the
acknowledgement is lost (the link drops, or the app stops), the instrument sends the same
packet again. It is recognised by being identical to the newest reading from that instrument
in the survey (for the DistoX that includes the sequence bit), and acknowledged without being
stored twice. A reading the disk couldn't take yet is not acknowledged; the instrument sends
it again, the app tries the disk again first, and acknowledges it once it is there.

`NewInstrumentFuzzTest` loses acknowledgements, drops links and restarts the app at random
while each instrument shoots, and checks every shot ends up in the survey exactly once.
`NewInstrumentProtocolTest` checks each packet reader against bytes written out by hand from
the protocol descriptions, including the examples in the Cavway's own document.

## Units

Every instrument sends metres and degrees. Readings are converted into the survey's own units
before they are stored (`LiveShots.inSurveyUnits`): a survey whose `survey.txt` says
`length=feet` gets feet in `shots.log`, and `survey.svx` tells Survex `*units tape feet`.
Grads are converted the same way. The `raw` packets keep the instrument's own values.

## Shots, legs and splays

Every reading is saved first, as a splay from the current station. When three normal shots in
a row agree (their vectors differ by under 5% of their length), the third
is saved as the next leg and the two before it get the same to-station, each as an edit line
(both in one write) in `shots.log`. Scan shots are always splays. Stations follow the shot
list's "Next leg" (the last leg's to-station, then the next number).

Three agreeing shots back along the leg just taken are its backsight, and are named that way:
3 to 2 after 2 to 3. All three have to reverse that leg closely (pointing within 2° of
straight back, sideways and up or down, and 3% of its length, or 10 cm on a short leg), so a real leg that only roughly turns back is still a new
one. When the instrument itself marks the shot as a backsight (the Cavway can), the loose
window below is enough. The next leg then starts from where the surveyor stands, station 3.

If the app stops between saving the third shot and naming the earlier two, all three readings
are still in the log; the earlier two just stay splays until renamed.

Backsights are marked on the shot list. A leg shot is a backsight when it is taken from an
earlier leg's to-station and either names that leg's from-station (3 to 2 after 2 to 3), or
points back along it within a loose window: length within 10% (or 30 cm), azimuth turned round
and inclination with the sign flipped within 15°. The second case is for surveys made before
backsights were named back along their leg (they say 3 to 4 rather than 3 to 2), and for
backsights too far off to be named as one. A backsight that agrees
with its foresight (the mean of that leg's shots) within 2° sideways and up or down, as
BCRA grade 5 asks, gets a quiet blue row; one further off gets a red row. Length is not judged.
Sideways is the difference in azimuth times the cosine of the inclination, because the steeper
the leg the more azimuth a small error makes: 2° sideways is 2° of azimuth on the flat, 4° on a
60° pitch and 7.7° on a 75° one. When both are within 5° of plumb only inclination is judged. Splays are never marked. See
`lib/survey-model/.../core/Backsights.kt`.

## Dropped links

After a drop the app tries again quickly three times (after 1, 2 and 4 seconds). If the
BRIC4 still can't be reached, it asks Android to wait for it in the background at low power
and reconnect the moment it is back in range (Android's "auto connect"). Every 60 seconds of
waiting it also makes one quick try, because the background wait can stall on some phones and
tablets. Disconnect (behind the instrument button) ends the wait. Shots taken meanwhile come in from the BRIC4's memory, as
below. To be confirmed on the Tab Active2: how soon it reconnects after walking back into range.

## No shot lost

The BRIC4 has no acknowledgement the app can hold back: Android's Bluetooth confirms each
indication before the app sees it. So the BRIC4's own memory is the safety net:

1. A reading counts as received only once it is synced to `shots.log`.
2. On every connect and every automatic reconnect, the app asks the BRIC4 for all readings
   after the newest one saved, so shots taken while the link was down come in. If the newest
   20 saved shot numbers have a gap, it asks from before the gap instead, which brings back a
   shot lost just before the app stopped.
3. When the shot numbers jump while connected, it asks from before the gap. If the memory
   doesn't fill it either, the screen names the missing numbers. A jump of more than 2,000 is
   not taken for lost shots: the screen says the numbering jumped.
4. A reading sent twice is stored once, recognised by instrument and shot number (`src` and
   `idx` in `shots.log`) and by being the same measurement: the same clock or the same numbers. A
   BRIC4 whose numbers start again, after a reset say, gives new shots old numbers, and those are kept.
5. The catch-up is skipped when the BRIC4 has been used for another survey since, so
   reopening an older survey never pulls in another survey's shots.

`lib/live-shots/src/test/.../live/Bric4CrashTest.kt` kills a stand-in app at random moments while a
simulated BRIC4 keeps shooting (and losing about one shot in ten on the way), and checks that
every shot the instrument took ends up in the survey exactly once.

Known limits:

- A survey's very first shot, if lost on the way, can't be told apart from an earlier survey's
  shots, so it isn't fetched. It is still in the BRIC4's memory.
- A measurement whose metadata packet is lost is stored without a shot number. When the
  catch-up brings it back with its number, it is recognised by its identical first packet
  (date, length and angles) and not stored twice: an edit gives the stored one its number and
  roll, and if it was deleted meanwhile it stays deleted. `Bric4FuzzTest` cuts the link at random
  points, including between a shot's two packets, and checks every shot is stored once.

## Permissions and Android versions

| Android | Needs |
|---|---|
| 8 to 11 (Tab Active2 is on 9) | Location permission and Location switched on; Android finds no Bluetooth devices otherwise. The app never reads the location. |
| 12 and later | Nearby devices permission (`BLUETOOTH_SCAN` with `neverForLocation`, `BLUETOOTH_CONNECT`) |

The app asks for these the first time the instrument button is tapped, offers to turn Bluetooth on, and
points to Location settings when needed.

## To try with a real DistoX, Cavway or SAP

None of the new drivers has met a real instrument. Worth checking:

- DistoX X310: it is listed when paired in Android's settings, and also when only switched on
  (the classic search), and pairing with 0000 works from the app. Shots arrive and the DistoX
  stops repeating them (its display shows them as sent); switch it off and on, or walk out of
  range, with shots taken meanwhile: they arrive once. Shot, Laser and Power off from the app.
- Cavway X1: the name it advertises (the app looks for `Cavway…` or `CVWY…`), whether it takes
  the 247-byte MTU, and that records stop repeating once acknowledged. Scan mode gives scan
  shots; a mark shows in the comment. Shot from the app turns the laser on and measures.
- SAP5: the PIN 000000 prompt while connecting; a shot over 32.8 m reads right.
- SAP6: legs stop repeating once acknowledged; legs taken while out of range arrive later.
  Shot, Laser and Power off from the app, and that an acknowledgement and a command close
  together are both seen.

## To try with a real BRIC4

On 27 December 2026 a real BRIC4 paired and its shots came in. Still worth checking:

- It connects on the Tab Active2 and on a newer phone.
- Shot and Scan from the app take measurements; the BRIC4's own button works too.
- Three shots from the same spot make a leg; scans become splays.
- Writing a time to 58d4 does make it resend memory. Switch the BRIC4 off mid-survey, take
  shots on it, switch it back on: the shots should arrive. Also walk out of range and back.
- The clock fields: the app reads months as 1 to 12. A shot's time shows in `shots.log`'s
  `raw` field.
- Whether a failed shot uses up a shot number, and is sent again from memory. Either way it is
  reported once and not counted as missing.
- Whether clearing the BRIC4's memory starts its shot numbers again.
