# Optimization log

The five-phase optimization and hardening pass asked for on 29 Dec 2026, on branch
`opt/deep-audit` (from `main` at 39c9e70). Each phase ends with the full library test suite
(`./gradlew libraryTests`, 339 tests at the start) and a commit. The Android app module can't
be built here (no Android SDK), so app changes are built and tested by GitHub Actions on every
push; this log says where a figure comes from.

## Phase 1: audit and baseline

### Architecture

- `lib/` holds 16 plain-Kotlin libraries with no Android code; `core/` bundles them for the app.
  Dependencies (`a: b c` means a uses b and c):
  - `durable` (atomic replace, synced append), `geometry`, `instrument`, `survey-model`: none
  - `survey-store`: survey-model, durable, survey-formats
  - `survey-formats` (Survex, Compass, Walls, CSV writers; Survex, Compass, TopoDroid readers): survey-model
  - `plot` (traverse layout, extended and projected profile): survey-model
  - `survex` (runs cavern, reads its .3d and log): survey-model, plot, survey-formats, survey-store
  - `stats`: survey-model, survey-store, plot, survex
  - `pdf`; `survey-sheet`: survey-formats, pdf
  - `sketch` (items, stroke log, SVG snapshots, symbols, renderer, anchoring to legs): survey-model, geometry, plot, durable, survex
  - `export` (sketch PDF and SVG): sketch, survey-formats, survey-sheet, pdf, survex, durable, survey-store
  - `live-shots` (instrument readings to shots): instrument, survey-store, durable
  - `backup` (SD card copy): survey-store, durable
- `app/` is one Android activity in Jetpack Compose (Material 3), with `AppModel` holding state,
  one background thread for every file write (`survey-io`), one for Survex, one for SD card
  backup, and Bluetooth links (BLE GATT and classic RFCOMM).
- External: Compose BOM 2025.06, Material 3, activity-compose 1.10.1, androidx.core 1.15;
  tests use JUnit 5 (libraries), JUnit 4 + Robolectric 4.15 + Roborazzi 1.46 (app pictures).
  Survex's cavern (C, GPL) is built with the NDK and run as a separate program.

### Data flow

1. A reading (typed, or from an instrument driver) goes to `SurveyFolder.record`, which appends
   one sealed line to `shots.log` and syncs it before returning; only then is the instrument
   acknowledged.
2. Edits, deletes and restores are new lines that point at the reading. `ShotReducer` replays
   the log into the shot list after every change.
3. `survey.svx` is rewritten from the shots after a 2 s pause; Survex runs 1.5 s after the last
   change, on its own copy, and its positions replace the quick traverse.
4. Screens read the shot list and redraw on a revision counter. The shot list, plot, sketch and
   stats each work out rows, next station names, backsight checks, extended profile directions
   and statistics from the whole shot list.
5. Sketches: each stroke is an item, appended to a stroke log and snapshotted to an SVG file
   every 50 changes; item points are tied to legs, so a Survex loop closure moves them.

### Baseline timings

Desktop JVM (OpenJDK 21, Intel(R) Xeon(R) Processor @ 2.10GHz), median of several runs after warming up,
from `./gradlew :core:test --tests '*Benchmarks*' -Dbench=true` on a 3,000-leg survey with
21,358 shots and a 4,000-item sketch. MB is memory allocated per run. The Galaxy Tab Active2
the app is built for is roughly 5 to 10 times slower. Phase 1 added the lines marked new
(the benchmark file only), and the memory column.

```
survey: 21358 shots
open a 3000-leg survey (read log, replay, check)                  49.83 ms      91.1 MB
replay the log (ShotReducer.reduce)                                2.65 ms       5.5 MB
group shots into rows (ShotRow.of)                                 2.79 ms       1.1 MB
find backsights (Backsights.checks)                                7.21 ms       4.6 MB
next station names x100                                          135.78 ms     350.9 MB
simple traverse layout                                             9.90 ms       7.3 MB
extended profile                                                   5.83 ms       3.5 MB
projected profile (best facing + project)                          2.03 ms       1.8 MB
Survex text (SvxWriter.write)                                     35.40 ms      47.9 MB
export data with LRUD estimates                                   20.66 ms      16.4 MB
Compass export                                                    32.44 ms      33.9 MB
Walls export                                                      54.00 ms      47.6 MB
CSV export                                                        31.48 ms      53.8 MB
survey sheet PDF                                                  91.19 ms     227.1 MB
stats (lineplot positions)                                        30.42 ms      17.2 MB
next station, worst case (after a loop closes) x100              162.65 ms     438.7 MB
shot list work per change (rows, next, backsights, header)         8.82 ms      12.0 MB
record 20 shots into the big survey (svx after a pause, as the app)      53.87 ms     113.3 MB
longest wait to read the shots while saving (worst of many)      574.13 ms
Survex cavern run (3000 legs)                                     77.31 ms      24.4 MB
is the Survex result for these shots? x3 (once per change each: strip, stats, plot)      29.54 ms      63.6 MB
stats with Survex positions                                       21.14 ms      30.9 MB
render 4000 sketch items                                          48.84 ms      80.7 MB
bounds of 4000 items (fit view)                                   54.46 ms     105.5 MB
20 taps: nearest of 4000 items (as the app does)                1237.82 ms     755.4 MB
20 taps: SketchRenderer.nearest                                   48.84 ms      25.5 MB
eraser over 4000 items, 20 touch points (isWithin)                36.94 ms      24.9 MB
eraser over 4000 items, 20 moves (PointEraser.sweep, as the app)      13.73 ms       0.5 MB
render a 30 m bedrock area                                        14.58 ms      17.9 MB
normalize 4000 items (every commit and relayout)                 141.01 ms     376.7 MB
tie a 40-point stroke to 2000 legs (anchorItem)                    8.38 ms       9.5 MB
smooth a 600-point stroke                                          1.27 ms       0.9 MB
write sketch SVG snapshot (4000 items)                           337.56 ms     656.4 MB
read sketch SVG (4000 items)                                     211.88 ms     209.3 MB
open a sketch with 4000 logged changes                            89.98 ms     208.6 MB
relayout 1500 anchored items after a survey change               205.85 ms     571.0 MB
sketch PDF (4000 items, 1:500)                                   502.45 ms    1030.6 MB
back up the big survey to a card                                   1.55 ms       3.3 MB
```

This machine is shared, so the same line differs by up to about 50% between runs (a second
baseline run: Walls 39 vs 54 ms, sheet PDF 144 vs 91 ms, relayout 288 vs 206 ms). Phase 4
therefore reruns each comparison three times and only counts a change of about 2 times or
more as a gain.

Lines marked as new: "next station, worst case", "shot list work per change", "longest wait to
read the shots while saving", "is the Survex result for these shots? x3", "stats with Survex
positions", "eraser ... PointEraser.sweep", "render a 30 m bedrock area", "normalize 4000 items".

Notes on the baseline:
- "20 taps: nearest ... (as the app does)" is out of date: the app already calls
  `SketchRenderer.nearest`. It is kept for comparison; the line after it is the real path.
- The slowest paths a person would feel: a screen waiting up to 0.57 s for the shot list while a
  reading is saved (the survey's lock is held through the sync and through rewriting survey.svx);
  three rebuilds of the Survex text per change to check the Survex result still applies
  (30 ms here, about 0.2 to 0.3 s on the tablet, on the main thread); normalizing items through
  text (141 ms for 4,000 items; every relayout pays it); taps on symbols drawing them to find
  their bounds; sketch snapshots (338 ms, 656 MB allocated).

### Flagged

Dead code (declared, never used):
- app: `InstrumentController.clearFound`, `compassWords` in Swivel.kt, `AppModel.showSurvex`
  (documented as for picture tests, which don't use it).
- survey-formats: `SurveyImport.passageAt` (internal).
- Public library API with no caller, kept because the libraries are published for reuse
  (docs/REUSE.md): `Path2.mirrorY`, `DistoX.vectorDip`.

Unused imports: ShotDialog.kt (`size`), SketchEdit.kt (`fillMaxWidth`), PlotScreen.kt
(`BorderStroke`, `heightIn`, `widthIn`, `Button`, `ButtonDefaults`), SketchScreen.kt
(`SketchOp`), SurveyImport.kt (`atan2`, `cos`, `hypot`, `sin`), Render.kt (`segmentDistance`).
Compiler warnings: 6 (4 about `==` on `LocalDate` in CardBackup.kt, which is equality, not identity, so harmless).

Fragile error handling and silent failures:
- `SurveyFolder.shots`, `typedLruds` and `pendingCount` take the survey's lock, which is also held
  through each sync and through the whole survey.svx rewrite, so the screen can stall.
- `SurveyFolder.writeSvxQuietly` drops write errors on purpose (survey.svx is a copy; the log is
  the record), but nothing tells the person a copy is stale.
- `SketchPanels` toolbar save swallows every exception.
- `SketchStore` falls back to an older snapshot on any exception, which also hides programming errors.
- Bluetooth cleanup (`close`, `disconnect`, `unregisterReceiver`) ignores errors: fine for cleanup.
- Sketch files: `NaN` and infinity are accepted on read and then make every later save fail.

Overly complex functions: `SketchScreen.kt` (1,265 lines; the canvas composable handles drawing,
every tool's gestures and the overlays), `PlotScreen.kt` (784), `AppModel` (681, every screen's state).

Suspected bugs to test in Phase 2 (from reading the code):
1. A backsight shot with a BRIC4 is named as the next leg (3 to 4), so Survex and every export put a station 4 on top of 2, and the next leg is misnamed.
2. `Backsights.checks` averages a loose backsight into the later real foresight of the same name, so a good backsight shows red.
3. Bearings just under 360 show and export as "360.0".
4. After a backsight, the next station suggested starts from the wrong station.
5. Sketch: a symbol whose leg was deleted is turned when it is tied to a new leg.
6. Sketch: `NaN` in a file loads, then every save fails.
7. Sketch: dragging one point in Select moves the wrong curve handle (app).
8. Sketch: the 50th change can disappear from the screen until a whole snapshot is written (app).
9. BRIC4: a shot half received before the link dropped is never completed on the catch-up.
10. BLE on Android 12 and older: a write without response is treated as done before Android is ready for the next request.
11. A screen read waits for a sync or a whole survey.svx write (measured above).
