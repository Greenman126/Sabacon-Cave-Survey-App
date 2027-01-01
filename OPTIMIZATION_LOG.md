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

## Phase 4: performance

Method: the Phase 1 benchmarks, unchanged, run three times after the work; the table gives the
median of the three against the median of the two baseline runs. Because the machine varies by up
to 50%, a change stays only if it gives about 2 times or more in time or in memory, here or
timed by itself. Every speed-up of code that writes a file was checked by writing all of them
(Survex, Compass, Walls, CSV, sheet PDFs, stats, sketch SVG and PDF, a read-back and a relayout)
with the Phase 3 code and with this code, and comparing the bytes: all identical.

### What changed

- **Reading while saving**: `survey.svx` is built and written outside the survey's lock, so
  screens and the next reading no longer wait for it. Several edits made together
  (`SurveyFolder.editAll`) are one append and one sync instead of one each; splay direction for
  many legs, and naming a leg's earlier shots, use it.
- **Is the Survex result still for these shots?** was worked out from the full text three times
  per change. The answer for the same shots is now remembered.
- **Station names**: the next name tries the first few candidates instead of building a set of
  every name; the set is built only when those are taken.
- **Reading a log**: times are read without the general date parser (which stays as the
  fallback), and numbers without `toDouble` where they are plain decimals.
- **Numbers to text**: `Decimals` rounds with whole numbers and appends into the text being
  built. Within 4 units in the last place of a half it falls back to the exact digits, so the
  text is the same as `String.format` gives (DecimalsTest checks this on random and half-way
  numbers).
- **Sketch files**: items are read by scanning and written by appending, with no splitting,
  regular expressions or intermediate strings. Rounding an item to what the file holds is done
  by arithmetic instead of writing and reading it back (SketchFuzzTest checks the two agree).
- **Finding what was tapped**: distances are compared squared, a curve whose box is farther than
  the best so far is skipped, and a symbol is only drawn to measure it when its box is near.
- **Ties to legs**: a leg's length and direction are worked out once, not per point.
- **PDF**: content is appended as bytes.
- **Screens** (app): the shot list, the strip above it, the plot and the sketch work out rows,
  backsights, next names and statistics once per change instead of once per redraw, and on
  another thread for surveys over 800 shots. The sketch keeps each item's marks and box, and
  skips items off the screen. The plot turns points in place into arrays and draws the lines in
  one call; its labels are measured once.

### Before and after

ms and MB allocated per run. "≈" marks changes within the machine's noise.

| Benchmark | Before | After | Time | MB before | MB after |
|---|---|---|---|---|---|
| open a 3000-leg survey | 51.0 | 34.0 | 1.5x | 92.6 | 55.8 |
| replay the log | 2.3 | 2.2 | ≈ | 5.5 | 5.5 |
| group shots into rows | 2.2 | 2.0 | ≈ | 1.1 | 1.1 |
| find backsights | 8.0 | 7.5 | ≈ | 4.6 | 5.2 |
| next station names x100 | 134.8 | 129.3 | ≈ | 299.6 | 14.1 |
| simple traverse layout | 11.8 | 17.8 | ≈ | 7.3 | 7.3 |
| extended profile | 6.2 | 5.8 | ≈ | 3.6 | 3.5 |
| projected profile | 1.5 | 1.1 | ≈ | 2.1 | 1.7 |
| Survex text | 35.0 | 22.3 | 1.6x | 47.8 | 23.5 |
| export data with LRUD estimates | 19.7 | 19.6 | ≈ | 15.8 | 15.3 |
| Compass export | 31.7 | 34.4 | ≈ | 33.8 | 27.8 |
| Walls export | 46.5 | 31.8 | 1.5x | 47.4 | 28.6 |
| CSV export | 42.7 | 24.6 | 1.7x | 53.8 | 32.0 |
| survey sheet PDF | 117.8 | 69.4 | 1.7x | 227.6 | 124.1 |
| stats (lineplot positions) | 27.4 | 30.4 | ≈ | 17.2 | 16.4 |
| next station, worst case x100 | 160.3 | 118.1 | 1.4x | 380.2 | 94.8 |
| shot list work per change | 8.1 | 9.3 | ≈ | 11.2 | 8.8 |
| record 20 shots into the big survey | 55.1 | 58.4 | ≈ | 113.3 | 113.2 |
| **longest wait to read the shots while saving** | 590.7 | 4.4 | 130x | | |
| Survex cavern run (3000 legs) | 86.2 | 86.7 | ≈ | 24.6 | 13.6 |
| **is the Survex result for these shots? x3** | 30.4 | 0.0 | gone | 64.3 | 0.0 |
| stats with Survex positions | 21.0 | 12.3 | 1.7x | 31.0 | 10.3 |
| render 4000 sketch items | 53.6 | 37.4 | 1.4x | 81.1 | 78.0 |
| bounds of 4000 items | 50.8 | 41.1 | 1.2x | 105.4 | 85.1 |
| 20 taps: nearest of 4000 (old way, for comparison) | 1255.6 | 397.6 | 3.2x | 755.4 | 78.2 |
| 20 taps: SketchRenderer.nearest | 43.0 | 32.4 | 1.3x | 25.5 | 7.7 |
| eraser, 20 touch points (isWithin) | 37.0 | 30.4 | 1.2x | 24.9 | 7.6 |
| eraser, 20 moves (PointEraser.sweep) | 13.7 | 13.9 | ≈ | 0.5 | 0.9 |
| render a 30 m bedrock area | 13.9 | 7.0 | 2.0x | 17.7 | 6.4 |
| **normalize 4000 items** | 135.5 | 11.6 | 12x | 376.7 | 16.8 |
| tie a 40-point stroke to 2000 legs | 7.8 | 7.5 | ≈ | 9.5 | 3.9 |
| smooth a 600-point stroke | 1.2 | 1.3 | ≈ | 0.9 | 0.9 |
| write sketch SVG snapshot (4000 items) | 332.9 | 189.9 | 1.8x | 656.4 | 197.4 |
| **read sketch SVG (4000 items)** | 217.5 | 57.0 | 3.8x | 209.3 | 69.2 |
| open a sketch with 4000 logged changes | 82.7 | 69.5 | 1.2x | 208.6 | 69.6 |
| **relayout 1500 anchored items** | 246.7 | 15.1 | 16x | 573.8 | 39.2 |
| **sketch PDF (4000 items, 1:500)** | 464.3 | 147.7 | 3.1x | 1030.5 | 159.6 |
| back up the big survey to a card | 1.6 | 1.9 | ≈ | 3.3 | 3.3 |

No line got slower beyond the noise. "Simple traverse layout" read 17.8, 9.8 and 18.9 ms in the
three runs against 13.6 and 9.9 before; its code is unchanged.

Parts timed by themselves, old and new in turn in the same process:

| Part | Before | After |
|---|---|---|
| distance to 3,000 paths | 137.6 ms, 76.6 MB | 31.9 ms, 0 MB |
| bounds of 3,000 paths | 4.0 ms, 11.4 MB | 1.3 ms, 0.1 MB |
| read 21,000 log times | 18.5 ms | 4.1 ms |
| 1 million lengths | 15.2 ms | 2.1 ms |

Drawing one frame, from the app's own screen code run in Compose for desktop on this machine
(500 legs, 3,000 sketch lines; median and worst of many, ms). It measures the work the screen
code does, not a tablet's frame rate:

| Screen | Before | After |
|---|---|---|
| turning the 3D plot | 21.7, worst 77.0 | 5.4, worst 7.5 |
| moving the plan | 2.3, worst 4.3 | 2.1, worst 2.8 |
| sketch, all of it in view | 6.9, worst 8.0 | 3.6, worst 4.8 |
| sketch, zoomed in | 6.8, worst 7.6 | 2.1, worst 2.6 |

### Tried and dropped

- A bit set of used station numbers for the next name: quicker in the worst case only, by less
  than 2 times, for a second code path. The candidates-then-set version replaced it.
- Plain square roots for every length: lost accuracy for steps below 1e-150 and above 1e150
  (GeomPropertyTest failed), so `lengthOf` uses `hypot` outside the safe range.
- Rewriting `Backsights.checks` (7 ms) and `Stations.next`: nothing near 2 times to gain.
- Snapshotting the sketch less often than every 50 changes: a longer log to replay after a crash
  for a write that is no longer noticed.

### Found on the way

- `NaN` in a sketch item's tie to a leg (`t`, `offset`, `weight`) was still accepted after
  Phase 3 and broke later saves the same way. It is refused now, with two more test cases.
- `InstrumentController.clearFound`, listed as removed in Phase 3, was still there. It is gone.

394 library tests pass (the 395th is the benchmark, off by default). New: BatchAndSvxTest (edits made together, survey.svx always ends up
the newest, a reading saved while it is being written), IsForCacheTest, the slow answers for
next names, numbers, times and rounding of sketch items.

## Phase 5: review of the whole change

Read `git diff 39c9e70..` line by line as a reviewer. No debug output, disabled tests or loosened
assertions were left. The review and the open notes from Phase 1 gave five more bugs, each
shown by a test that failed before its fix:

| Bug | Fix | Test |
|---|---|---|
| An instrument that sends a shot again while its first copy is still only in memory (the disk refused it) was told the shot is safe. If the app stopped then, the shot was gone from both. | The app tries the disk again first, and answers "already had" only for what is on disk. | UnsavedAndDamagedTest.aReadingSentAgainWhileItIsStillUnsavedIsNotAcknowledged |
| A write that failed part way (a full disk) left half a line behind, or the same line twice once it was tried again. Both were then reported as damage for good. | A failed append takes back what it wrote. The very same line twice counts once. | DurableTest.anAppendThatFailsLeavesTheFileAsItWas, UnsavedAndDamagedTest.theSameLineTwiceIsNotDamage |
| One line torn by a power cut opened the recovery screen at every start, for ever. | Continue on that screen adds a note to the log naming the lines already shown. The lines stay, and new damage is still shown. | UnsavedAndDamagedTest.damageAlreadyShownIsNotReportedAgainButNewDamageIs |
| A BRIC4 shot number far beyond the last one (a bad packet, a reset) made the app list every number between, up to 4 billion, until it ran out of memory. | A jump of more than 2,000 is reported, not listed. | Bric4DriverTest.aWildJumpInShotNumbersIsReportedNotListed |
| Stats showed 99.96 m as "100.0 m" and 9.97% as "10.0%" next to whole numbers. | The rounded value decides. | SurveyStatsTest.formatting |

Looked at and left:
- The Bluetooth search's receiver is registered as exported. Android's own advice for Bluetooth
  broadcasts, which come from a separate system app; no other app may send that broadcast.
- CSV cells that start with a tab keep it: spreadsheets show them as text.

Docs brought up to date: `docs/FILES.md` (edits that complete a cut-off reading, notes in the
log, writes taken back), `docs/INSTRUMENTS.md` (how backsights are named, what has met a real
BRIC4), `README.md` (benchmarks, instrument status).

## Summary

**Bugs fixed: 20.** 11 found by the Phase 2 tests, 3 in the Android app found by reading it,
1 in Phase 4 (NaN in a sketch tie), 5 in Phase 5. The ones that could have cost data or given a
wrong survey: backsights saved as new stations; a shot acknowledged before it was on disk; a
half-received shot never completed; numbers that aren't numbers stopping every later save of
a sketch or of survey.svx; the 50th sketch change vanishing from the screen.

**Tests: 339 to 399** in the libraries, 60 new. Four libraries that had none now have their own.

**Speed** (desktop, 3,000-leg survey, 4,000-item sketch): the longest wait for the shot list while
saving 591 to 4 ms; sketch follows a loop closure 247 to 15 ms; sketch PDF 464 to 148 ms; opening a
sketch snapshot 218 to 57 ms; drawing a turning 3D frame 21.7 to 5.4 ms; most exports about a
third quicker and with half the memory. Every exported file is byte for byte what it was.

**Still risky, for a look by a person:**

1. The Bluetooth LE changes (waiting for Android's write callback on Android 12 and older,
   trying a busy write again on 13 and later, the MTU time limit) have run only against
   simulated instruments. Try a BRIC4 connection, a dropped link and Get missed on a real tablet.
2. Backsights taken with an instrument are now named back along their leg. The window is tight
   (2 degrees, 3% of length), but a real leg that turns exactly back on the last one, to the same
   length, would be named as its backsight. Older surveys keep the names they have.
3. The BRIC4 asks its memory for everything since the last saved shot. Shots taken meanwhile
   with another app come in too.
4. SD card backup wrote the whole of a changed file each time, so a long survey wrote its
   whole `shots.log` again every few seconds while shooting. Done since: see
   "Writing little while shooting" in [docs/CARD-BACKUP.md](docs/CARD-BACKUP.md).
5. DistoX, Cavway and SAP drivers have not met a real instrument.
6. `SketchScreen.kt` and `PlotScreen.kt` are still long files that do several jobs each.

## After the five phases: other methods compared

On branch `opt/deep-audit-04psuh`. Each other way of doing something was built and measured against
the present one on data where the right answer is known; the better one is now in the app, with a
test that compares the two.

### Smoothing a drawn line: changed

60 made-up hand strokes with a known line behind them (a wandering wall, a third with a sharp
corner), reported as a touch screen would with a tremor of 0.4 or 0.9 dp. Average distance from the
line that was meant, furthest the line jumps from the pen as it lifts (both in dp), and points kept:

| Way | At paper size | Zoomed out 4x | Zoomed in 4x |
|---|---|---|---|
| **before**: curves within 5 cm of the pen | 0.50, 1.2, 22 | 0.43, 0.3, **70** | **1.77, 4.9**, 9 |
| curves within 1.5 dp of the pen | 0.54, 1.4, 21 | the same | the same |
| Catmull-Rom through a simplified line | 0.70, 2.4, 26 | the same | the same |
| averaged over 5 dp, then within 1 dp | 0.52, 1.5, 20 | the same | the same |
| **now**: averaged over 3 dp, then within 1 dp | **0.43**, 1.2, 22 | the same | the same |

With the larger tremor: before 0.97 at paper size and 97 points zoomed out; now 0.80 and 26. The old
limit in metres was too tight zoomed out, where it kept every shake of the hand, and too loose zoomed
in, where the line visibly left the pen. Time is unchanged, about 0.15 ms a stroke. `SmoothAtAnyZoomTest`.

### Judging a backsight on a steep leg: changed

20,000 made-up backsights at each slope, half a degree of noise in each shot. Good ones marked red,
and ones 4 degrees off to the side that were let through:

| Slope | Before: 2° of azimuth, up to 75° | Angle between the two directions | Now: azimuth times cosine |
|---|---|---|---|
| 0° | 1.0%, 0.2% | 1.9%, 0.1% | 1.0%, 0.2% |
| 40° | 3.7%, 0% | 1.8%, 0.1% | 1.0%, 0.2% |
| 65° | **24%**, 0% | 1.9%, 0.2% | 1.0%, 0.2% |
| 74° | **44%**, 0% | 2.1%, 0.1% | 1.2%, 0.2% |
| 76° | 2.6%, **95%** | 1.8%, 0.2% | 0.9%, 0.3% |

The angle between the directions is as sound, but on the flat, where most legs are, it would mark
more good backsights red than today. Within 5 degrees of plumb a compass says nothing, so there only
the inclination counts, as before. The same rule names a backsight as one when it is shot, so steep
ones are now recognised too. `BacksightSteepTest`.

### Compared and left as they are

- Taking three shots as a leg: already compares directions and lengths in space (within 5%), which
  is right at any slope.
- Finding the nearest line to a tap, station names, number and time formats, saving in the
  background: compared in Phase 4 above.

### Screens

Three new looks, the research behind them and what was measured: [docs/LOOKS.md](docs/LOOKS.md). The
tests for them found two faults of their own before they were done: the shot list no longer went to a
new shot on a phone, and *Metres* broke in two in the New survey form with large text.

### A radial mode: ways compared before one was built

Asked for on 29 Dec 2026. The same jobs (a symbol from rows A and B, undo, erase, draw, select, edit,
move, redo, fit; symbols weighted most) worked through on each way of setting the sketch out, from
400 pen positions each, a finger landing 1.5 mm from where it aims
([Bi, Li and Zhai 2013](https://research.google.com/pubs/archive/41645.pdf)), twice that in gloves.
Phone 411 x 800 dp; `RingChoiceTest` prints the other windows too:

| Way | Touches | Hand travels, mm | Misses, finger | Misses, gloves | Covers when open, cm2 |
|---|---|---|---|---|---|
| Classic's bars | **1.58** (1.16 on a tablet) | 67 | 0.36% | 29% | 0 |
| One button, tools, then symbols a step deeper | 2.64 | 95 | 0.07% | 30% | 9.6 |
| One button, tools and symbols on two rings at once | 2.16 | 105 | 0.06% | 27% | 21.3 |
| **Two buttons, a ring each** | 2.16, or 1 flicked | 95 | **0.04%** | 25% | 9.6 |
| A quarter fan in the corner | 2.16 | 94 | 0.06% | 29% | 13.6 |
| A ring where the pen is | 2.64 | **13** | 0.04% | **18%** | 9.6 |

So the sketch has two buttons with a ring each, and the ring where the pen is as well, since it
takes a seventh of the travel. The order is the same with every job weighted alike. The gloves column
is a straight doubling, so it only ranks them.

**What opens a ring where the pen is.** A press held still was ruled out. By the rests people make
before dragging anyway (131 ms on average, spread 71; 14 of 789 over half a second), a ring after
250 ms would take 19 strokes out of 300, after 333 ms 5, and after 500 ms up to 5. A two-finger tap, a right
click and the pen's side button take none: all three did nothing, or only worked as drags, before.

**Found on the way: the pen's side button never erased.** Sent as Android sends it, a pen with its
side button held only drew: Compose counts that button as a primary one, and the sketch asked for a
secondary one. Fixed in every look (`penButton`), and `RingUseTest` holds the button down and drags.
Samsung's S Pen may also send made-up actions while the button is held, which Compose doesn't know;
they are turned into the ordinary ones (`plainPen`). Reports of the same in other apps say only that the
actions are unknown ones, so the numbers used (211 to 214) need a try on a real pen.

### Upright, only the shots

Asked for on 29 Dec 2026. Before, the shot screen held upright showed:

| Window, dp | Side by side | Radial | Classic | Big buttons |
|---|---|---|---|---|
| 360 x 640 to 600 x 960 | the shots | the shots | the shots | the shots |
| 800 x 1280 (10-inch tablet) | the shots | the shots | a strip beside them with the length and loops | that strip and a small plot |
| 924 x 1480 (13-inch tablet) and up | **the plot beside them** | the shots | the same strip | the strip and the plot |

Now all four show the shots alone, right across the window, with the length and loops on one line under them.

**Found on the way: turning the device lost the place in the list.** In Classic and Side by side the list
was a new one after each turn, so it jumped to the newest shot from wherever someone was reading; in
Side by side the plot went back to its plan and the sketch shut its open panel. In the looks that did keep the
place, turning to a shorter window left the newest shot below the edge. The place is now kept apart
from the list (`ShotPlace`) and the pane moves whole. `LookTurnTest` failed on all of these before.

### Radial for everything

Picked on 29 Dec 2026 ("Let's make radial the style for everything for now"). The app opens in it, once
even where another look had been picked before, and the other four stay under Look. Two sets of toolbars
were left in it and are on rings now: the Surveys screen's six buttons, and the steps of the plot's 3D and
projected views. The projected view's 15 degree steps went, as the dial is quicker for a large turn. The APK
built for each look is gone from the build: there is one again.

### Side by side rebuilt, and the app's look again

1 January 2027. Ways weighed for a look with every button in sight:

- **Two panes on a screen kept upright.** Side by side showed its panes only sideways, and the app stays upright
  until someone allows turning, on another screen. Turning by itself from the start was passed over, since upright is
  the wanted start. Instead a button among the places turns the screen there and then, and back.
- **The places in the sketch.** They were left out on a phone for the drawing's sake, so the plot was two touches away.
  They are there now, at 7% of the screen.
- **Symbols on a phone.** One bar held two or three of the eight. A row of their own shows seven for another 5%.
- **Where panes begin.** 840 dp left out phones 360 dp wide and 740 to 800 tall. At 700 the list keeps
  its 300 dp and the plot has as much again.

Found on the way, by asking for every button by name in nine windows: **Best** on the projected profile ran off
the edge of a small phone in every look with bars, and the headings FROM and TO ran together in a narrow list. Both fixed.

### Slow on the phone

1 January 2027 ("It feels slow. Optimize it"). Nothing had measured the app on Android itself, only the code under
it on a computer, so `tools/speed` now uses it on an emulated phone in CI ("Speed on an emulator") with a made-up
survey of 80 legs, 560 shots and 480 sketch items, and prints how long the app's own thread takes.

**The cause was the kind of build.** Every APK handed out had been a debug build. Android makes no code ready ahead
for one and Compose keeps its checks in. The APK is now an optimized build, signed with the same key so that it
installs over the last one, with a list of what to make ready at install (`baseline-prof.txt`).

**Then the app itself**, which did more than it had to at each change of screen:

- **Nothing is worked out twice.** Shots, Plot, Sketch and Stats each worked out loops, figures and the stations' places
  again whenever they came up. They are kept for the open survey now (`WorkedOut`), and only for the very shots they came from.
- **Buttons.** Each had an animation ready for a shadow it never shows, and a tooltip ready to open. A button is one box
  now (`Buttons.kt`), and its name is made when it is held.
- **Shot rows** are laid out in one pass where they were rows in rows, measured twice.
- **Drawing.** The line under the pen has a layer of its own, so the sketch isn't drawn again at each move of the pen.

Milliseconds of the app's own thread on the emulated phone, before and now (16 is one frame at 60 a second):

| | Before | Now | After a night on the charger |
|---|---|---|---|
| Opening the survey, longest wait | 2,495 | 116 | 22 |
| To Plot | 194 | 27 | 15 |
| To Sketch | 263 | 40 | 25 |
| To Stats | 99 | 23 | 22 |
| Back to Shots | 195 | 42 | 16 |
| A frame while flicking the list | 27 | 7 | 2 |
| A frame while drawing | 22 | 2 | 2 |
| A frame while moving the sketch | 22 | 5 | 3 |

Nearly all of it is the build. The app's own part shows on a computer, where a change of screen takes about a fifth
less work than it did, and in drawing, which in a debug build went from 22 to 4. An emulator says nothing sure about a
phone's graphics, and none of this has been timed on a real phone yet.

Passed over: keeping every screen alive behind the one showing. Changing would cost nothing, but the sketch is
written and closed on leaving it, and that is what keeps a drawing safe.

165 pictures of the screens before and after are the same, but for the edges of some digits by less than a pixel.
