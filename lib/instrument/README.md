# instrument: BRIC4, DistoX, Cavway and SAP over Bluetooth

Package `cavesurvey.core.instrument`. Depends on nothing but the Kotlin standard library.

The instrument layer, with no Android code and no survey storage:

- `GattLink` / `GattCallback`: the few Bluetooth LE operations a driver needs (open, subscribe, write, close). The app's Android implementation is `app/.../instrument/AndroidBleLink.kt`, one file you can copy.
- `Bric4` (packet layouts, commands, error codes), `Bric4Assembler` (primary + metadata + errors packets into one `InstrumentReading`), `Bric4Driver` (connect, reconnect, catch up on shots taken while out of range).
- `ByteLink` / `ByteCallback`: a classic Bluetooth serial link (the DistoX). The app's Android implementation is `app/.../instrument/AndroidRfcommLink.kt`.
- `PacketDriver`: the shared part of the DistoX, Cavway and SAP drivers (reconnecting; acknowledging a reading only once it is saved; spotting one sent again).
- `DistoX` / `DistoXDriver`, `Cavway` / `CavwayAssembler` / `CavwayDriver`, `Sap` / `Sap5Driver` / `Sap6Driver`: each instrument's packets and driver, written from its published protocol (see docs/INSTRUMENTS.md).
- `InstrumentHost`: what the driver calls with each reading and state change. You implement it; `live-shots` has one that saves into a survey.
- `InstrumentRegistry.identify(name, services, transport)`: picks the driver from the advertised name or service.
- `SimulatedBric4`: a pretend BRIC4 that is also a `GattLink`, for tests and demos (drop packets, lose the link, take shots).
- `DriverLoop` / `ExecutorLoop`: the single thread the driver runs on.

## Example

A complete example that compiles and runs (it is part of the tests) is in [docs/REUSE.md](../../docs/REUSE.md#instrument-and-live-shots-a-bric4-into-a-survey).

## Gotchas

- Everything in a driver runs on its `DriverLoop`; call it from that loop or post to it.
- `InstrumentHost.record` must save the reading before returning `SaveOutcome.SAVED`; the driver uses that to decide what to fetch again after a reconnect.
- `InstrumentHost.newestReading` lets the DistoX, Cavway and SAP6 drivers recognise a reading sent again after a lost acknowledgement; without it a repeat is stored twice.
- Not yet tried with any real instrument (see docs/INSTRUMENTS.md).

## Using it in another project

See [docs/REUSE.md](../../docs/REUSE.md): copy this folder's `src/main/kotlin` (and the libraries it depends on), include it as a Gradle module, or `./gradlew :lib:instrument:publishToMavenLocal` and depend on `cavesurvey:instrument:0.1.0`. Licence: GPL-3.0 (see [LICENSE](../../LICENSE)).
