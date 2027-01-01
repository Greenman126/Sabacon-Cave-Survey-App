# Sabacon

A cave survey app for Android tablets, built for the Samsung Galaxy Tab Active line and
gloved hands underground. It follows the usual BRIC4 and DistoX survey workflow, saves everything as readable
files, runs survey data through Survex, and is built so that no crash can lose a reading.

Status: **early.** Surveys can be made, shots typed in or taken over Bluetooth with a BRIC4,
DistoX (X310), Cavway X1 or Shetland Attack Pony (SAP5, SAP6), Survex runs on the device, and
sketches can be drawn. A real BRIC4 has paired and sent its shots; the other instruments have
only been tried against simulated ones (see `docs/INSTRUMENTS.md`).

The app was called Cave Survey until 29 December 2026. Surveys already on a phone depend on the
folder name `Documents/CaveSurvey`, the app id `cavesurvey.app` and the first line of each file
(`# cave-survey …`), so those keep the first name. The name people see is in `AppName.kt` and
`strings.xml`.

## What is here

| Part | What it does |
|---|---|
| `lib/` | Everything that isn't screens, as 16 small plain-Kotlin libraries with no Android code (survey data, crash-safe files, the survey store, import and export formats, plots, Survex, stats, sketching, PDF, the instrument protocols, card backup). Each builds and tests on any computer with a JDK and can be lifted into another project on its own: see [docs/REUSE.md](docs/REUSE.md) and the README in each folder. |
| `lib/*/src/test` | Unit tests, cut-file and corruption tests, and kill-the-app crash tests, next to the code they test. |
| `core/` | All the libraries in one dependency, which is what the app uses, and the tests that check several libraries together. |
| `app/` | The Android app: survey list, shot list, typing shots in, editing and deleting, and the recovery screen. |
| `docs/TABLET.md` | What the Galaxy Tab Active2 can do and how the app is sized for it. |
| `docs/FILES.md` | The survey folder and file formats. |
| `docs/LINEPLOT.md` | The lineplot screen, how it places stations today, and where Survex plugs in. |
| `survex/` | Survex's cavern, built for Android and run on the device as a separate program. See `docs/SURVEX.md`. |
| `docs/LOOKS.md` | Side by side, the look the app opens in, and the four others it can have, the research on button size, gloves, walking and dark viewing behind them, and how they fit any window. |
| `docs/SKETCH.md` | The sketch screen: the app's own cave symbols and line styles, SVG files with a stroke log, and strokes that follow loop closure. |
| `docs/IMPORT.md` | Importing Survex, Compass and TopoDroid files as new surveys. |
| `docs/CARD-BACKUP.md` | The SD card backup: a copy of each survey kept on the card as you go, and restoring from it. |
| `docs/INSTRUMENTS.md` | The instrument layer, the BRIC4, DistoX, Cavway and SAP protocols, how no shot is lost, and what to try with real instruments. |
| `docs/REUSE.md` | How to use the libraries in another project, with examples that the tests compile and run. |

## Building

The libraries and their tests (any computer with JDK 17 or newer):

    ./gradlew libraryTests

One library alone, for example the survey formats: `./gradlew :lib:survey-formats:test`.

The app needs the Android SDK (Android Studio, or `ANDROID_HOME` set) and the Android NDK,
which builds Survex's cavern (`ANDROID_NDK_HOME`, or an NDK installed in the SDK):

    ./gradlew :app:assembleRelease

GitHub Actions builds both on every push. The APK is attached to each run as `sabacon-apk`. It is
the optimized build, signed with the key in `app/debug.keystore`; a debug build (`assembleDebug`) is several
times slower on the screen, and is for looking into faults only. `tools/speed` times both on an emulator.

The benchmarks (a 3,000-leg survey and a 4,000-item sketch) are off by default:

    ./gradlew :core:test --tests '*Benchmarks*' -Dbench=true

`OPTIMIZATION_LOG.md` has what they gave before and after the December 2026 pass, and what is
known to be slow or risky still.

## The safety rules

1. **Save before acknowledging.** A reading is synced to storage before the app shows it or
   tells the instrument it arrived.
2. **Never change or erase in place.** `shots.log` is only appended to. Edits, deletes and
   restores are new lines that point at the original reading.
3. **Readable files are the record.** Each survey is a folder of text files in
   `Documents/CaveSurvey`, which Android keeps if the app is removed.
4. **Whole files are replaced atomically.** A new copy is written to a temporary file,
   synced, then renamed over the old one; older copies are kept in `backups/`.
5. **Open into recovery, never into a crash.** At start-up every survey is checked; damage
   is reported on a recovery screen with what is intact, and skipped, never deleted.

## Licence

GPL-3.0. The app's code, sketch symbols and instrument drivers are its own; no code is copied from
TopoDroid or SexyTopo. The drivers are written from each maker's published protocol (see
`docs/INSTRUMENTS.md`). It reads TopoDroid's archive files as an import format. It runs
Survex's cavern (GPL-2.0-or-later, in `survex/`), and the `.3d` reader is adapted from Survex's img.c.
