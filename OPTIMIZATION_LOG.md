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

## Phase 2: edge-case and property tests

### Coverage before

Four libraries had no tests of their own: `durable`, `geometry`, `pdf` and `survey-sheet`
(they were only reached through other libraries' tests), and `survey-formats` had 8.

### Tests added (42, in 10 files)

- `durable/DurableTest`: empty and 200 kB appends, 8 threads appending at once (no line cut
  into), replace into a missing folder, empty replace, no temporary files left, keeping only the
  newest backups in order, backups made in the same millisecond, other files and temporary
  copies ignored.
- `geometry/GeomPropertyTest` (random inputs against slow answers): segment distance against
  2,000 samples, `distanceTo` against the flattened polyline, bounds hold every flattened point,
  `Affine.after` is one map then the other, turns keep distances, `Measure` over zero-length
  pieces, lengths at 1e-200 and 1e9.
- `pdf/PdfTest`: 40 random documents with NaN, infinity, huge and negative numbers, brackets,
  backslashes and non-Latin text: every object is where the xref says, every stream as long as
  its `/Length`, no "NaN" in the file; font widths.
- `survey-sheet/SurveySheetEdgeTest`: empty survey, splays only, 400 legs with 40-character
  names, 100 km legs, -90 and +90 degrees and long comments.
- `survey-formats/ExportEdgeTest`: bearings just under 360 in Walls, Compass and CSV; a CSV
  reader round trip of 300 nasty comments (commas, quotes, line breaks, formula starters);
  18 odd station names in Survex and Walls; zero, huge, 720 degree, NaN and infinite readings
  in every format, in metres, feet, degrees and grads.
- `survey-model/BacksightEdgeTest`: backsights named as the next leg, a real leg that turns
  straight back, the next station after a backsight, empty and deleted surveys, name edge
  cases, and 5,000 random bearing averages (always 0 to 360 and within the shots' spread).
- `survey-store/StoreEdgeTest`: reading the shots while another thread holds the survey;
  6 threads saving, editing and deleting at once, then reopened; an edit line that sets a
  number to NaN; an empty survey.
- `sketch/SketchEdgeTest`: a symbol whose leg was deleted; NaN and infinity in six item
  fields; the quick nearest-item search against measuring every item (40 random sketches,
  800 taps); point-symbol distance against its definition.
- `live-shots/BacksightNamingTest`: a close backsight shot with the instrument, a leg that only
  roughly turns back, a shot the instrument marks as a backsight.
- `live-shots/Bric4HalfShotTest`: a test link that cuts the BRIC4 link just after a shot's
  first packet, then the catch-up from the instrument's memory.

### Results: 381 tests, 11 fail, each a real bug

| Test | What it shows |
|---|---|
| BacksightNamingTest.aCloseBacksightIsNamedBackAlongTheLeg | A backsight shot with the instrument is named 2 to 3 (a new station) rather than 2 to 1, so Survex and every export put station 3 on top of station 1. |
| BacksightNamingTest.aShotTheInstrumentMarksAsABacksightUsesTheLooseWindow | Same, when the instrument itself marks the shot as a backsight (Cavway). |
| BacksightEdgeTest.theNextLegAfterABacksightStartsWhereTheSurveyorIs | After 2 to 3 and its backsight 3 to 2, the next leg is offered as 2 to 4, not 3 to 4. |
| BacksightEdgeTest.aBacksightNamedAsTheNextLegIsNotAveragedIntoThatLeg | A good backsight shows 45.5 degrees off (a red row), because an older backsight named as that leg was averaged into its foresight. |
| ExportEdgeTest.aBearingJustUnderNorthIsNeverWrittenAs360 | 359.97 is written as "360.0" in Walls (and "360.00" in Compass and CSV for 359.996). |
| ExportEdgeTest.extremeNumbersAndNumbersThatAreNotExportCleanly | SvxWriter throws on a shot whose number is NaN (which a bad edit line can give, see below); survey.svx is then never written. |
| StoreEdgeTest.anEditToANumberThatIsNotOneIsIgnored | An edit line with `az=NaN` or `dist=Infinity` is applied, so the shot's numbers stop being numbers. |
| StoreEdgeTest.readingTheShotsNeverWaitsForASave | Reading the shot list waits for the survey's lock, which is held through every sync and survey.svx rewrite (up to 0.57 s measured in Phase 1). |
| SketchEdgeTest.aSymbolWhoseLegWentKeepsItsAngle | A symbol tied to a deleted leg is turned 90 degrees when it is tied to the nearest other leg. |
| SketchEdgeTest.notANumberInASketchFileIsRefused | `w=NaN` and the like are read, and then every later save of that scrap fails. |
| Bric4HalfShotTest.aShotCutOffAfterItsFirstPacketIsCompletedFromMemory | A shot cut off after its first packet is never completed: the catch-up's copy is dropped as a repeat, so it keeps no shot number and no roll. |

Suspected in Phase 1 but not testable here: bug 7 (Select drag moves the wrong curve handle),
bug 8 (the 50th sketch change disappears during the snapshot) and bug 10 (BLE write without
response on Android 12 and older) are in the Android app, which can't be built on this machine.
They are fixed in Phase 3 and checked by the app's own tests on GitHub Actions where those
reach them.

Every other new test passes: the durable writes, geometry, PDF structure, survey sheet, CSV
round trip, odd station names, 6-thread saving, nearest-item search and bearing averages held
up. The failing tests are committed failing on purpose, as the record of each bug; Phase 3
makes them pass without changing them.

## Phase 3: root-cause fixes and cleanup

All 11 failing tests from Phase 2 now pass, unchanged. 382 tests pass (one more test added
here, for the new check on readings).

| Bug | Cause | Fix |
|---|---|---|
| Backsight shot with the instrument named as a new station | `LiveShots` always named three agreeing shots as the next leg. | `Backsights.reversedLeg` finds the leg the shots reverse; the leg is named back along it (2 to 1) when every shot agrees within 2 degrees and 3% of length, or within the loose finding window when the instrument marks it as a backsight. A real leg that only roughly turns back keeps the new station's name. |
| Next leg starts from the wrong station after a backsight | `Stations.next` took the last leg's to-station. | It skips legs first shot after their reverse, so the surveyor stays where they were. |
| Good backsight shown 45 degrees off | `Backsights.checks` added a loose backsight to the shots of its named leg. | Loose backsights are kept apart, and used only when no real shots of that leg exist (so a real leg that turns straight back still has its own backsight found). |
| "360.0" in exports | Bearings were rounded after being put in 0 to 360. | `Decimals.bearing` wraps after rounding; Walls, Compass, CSV and the survey sheet use it (and grads go to 400). |
| SvxWriter throws on a shot that isn't numbers | `measure` requires finite numbers. | Such a shot is left out with a comment line, as the other exports already do. |
| An edit line can set a number to NaN | The replay applied any number it could parse. | NaN and infinity in an edit leave the shot as it was. |
| Reading the shots waits for a save | The getters were `@Synchronized` on the lock held through syncs and survey.svx rewrites. | The replayed result is immutable, so it is published through a `@Volatile` field and read without the lock (the unsaved count too). |
| Symbol turned when its leg is deleted | Relayout turned it by the angle between the new leg and the deleted one. | It keeps its angle and turns with the new leg from then on. |
| NaN in a sketch file breaks every save | Optional numbers were read without a finite check. | NaN or infinity in any number makes the item unreadable, like other damage; unreadable numbers still fall back as before. |
| Half-received BRIC4 shot never completed | The assembler kept the last primary packet across reconnects and dropped the catch-up's copy as a repeat; `LiveShots` only skipped a full copy of a kept shot. | The assembler forgets it on a new link; the full copy completes the kept shot with an edit (`idx`, `roll`, `raw`, new edit keys that only apply to a reading with no number yet; older copies of the app ignore them), and the replay then counts it as that reading. |

App fixes (built and tested by GitHub Actions):
- Select, dragging one point of a curve moved the curve handle that belongs to the previous
  point, putting a kink there. Now only the handles next to the point move.
- A sketch's 50th change waited for the whole snapshot before showing; the change is shown
  first, then the snapshot is written.
- Bluetooth LE on Android 12 and older: a write without response was taken as finished at
  once, while Android was still busy with it and would refuse the next request. The link now
  waits for Android's callback (up to 1 s, skipping it if it comes later). On Android 13 and
  later a write refused as busy is tried again (up to 5 times, 40 ms apart) instead of ending
  the link. A device that connects with an error status, or never answers the MTU request,
  no longer leaves the link waiting.

Validation at a module boundary: `SurveyFolder.record` refuses a reading that isn't numbers
with a plain message, before it takes an entry number.

Cleanup:
- Removed dead code: `InstrumentController.clearFound`, `compassWords`, `SurveyImport.passageAt`.
  `AppModel.showSurvex` stays: it is the hook the screen picture tests on other branches use.
- Removed 13 unused imports (ShotDialog, SketchEdit, PlotScreen, SketchScreen, SurveyImport, Render).
- The app's own number formatting duplicated `Decimals.fixed` with `String.format`; it now
  calls `Decimals.fixed`, which gives the same text (DecimalsTest checks this against
  `String.format`) and is many times quicker.
- Explicit return types on the geometry library's public one-line functions.

Left as they are, with the reason:
- `SketchScreen.kt` and `PlotScreen.kt` are long composables, but they can only be built and
  tried on GitHub here; splitting them without a device to try them on risks more than it saves.
- `PdfDecimals` copies `Decimals` on purpose, so the PDF library needs nothing else.
