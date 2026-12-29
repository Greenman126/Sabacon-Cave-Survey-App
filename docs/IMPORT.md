# Importing surveys

**Import** on the survey list reads a survey file from another program and makes a new
survey from it. An import never changes a survey already in the app: each survey is written
whole into a hidden `.import-…` folder and then renamed to a free folder name, so a crash
part-way leaves nothing half-made in the list, and a name already in use gets `-2`, `-3`.
Before anything is saved the app shows what the file holds, with any notes on what was left
out. Imported shots are marked with where they came from (`src=imported from Survex` in
`shots.log`, the Instrument column of the CSV export).

| File | Becomes |
|---|---|
| Survex `.svx` | One survey per `*begin` block that holds shots, with that block's `*date`, `*team` (`pictures` is the sketcher), `*units`, `*declination` and `*instrument`. Normal data in any column order, backsights (as shots taken back the other way), `*calibrate`, `*flags duplicate/surface/splay`, `*case` (without it, names that differ only in capitals are one station, as in Survex, spelled as the file first does). Splays: `-`, `.`, `..` stations, or a made-up station under `*flags splay` (TopoDroid's `1a`). Passage data becomes LRUD splays. The app's own Survex files bring back every shot, the excluded ones and those with no station yet included, the directions set for the extended profile, and the survey comment, however many lines it has. |
| Compass `.dat` | One survey per survey in the file (they are separated by form feeds, or by the next `SURVEY NAME` where an old file lacks one), named by `SURVEY NAME` with the cave from the first line. (Compass keeps 12 letters of the name; an export of the app's own with no cave filled in has the whole name on the first line, and it is used.) Files from every version of Compass are read: see [Compass versions](#compass-versions). Compass stores feet and degrees; surveys whose FORMAT says metres come in as metres, the rest as feet. Backsights become shots the other way (turned round first if the file stored them corrected), LRUD becomes four splays, `CORRECTIONS` are applied (to backsights too when there is no `CORRECTIONS2`), flag `L` is duplicate, `X` is excluded, and `S` or a name starting with `)` is a splay. `P` only keeps a shot off Compass's plot, so it comes in as an ordinary shot, with a note. `PREFIX` goes in front of the station names as Compass does it (`N|A1`), so two surveys that both have an A1 stay apart in anything made from them. |
| TopoDroid archive `.zip` | TopoDroid's own backup (Archive, in TopoDroid's `zip` folder): `manifest` and `survey.sql`. Every shot as TopoDroid holds it: the extra shots of a leg stay as repeated legs, splays as taken (a splay with only a To station is turned round), surface/duplicate/commented flags, left/right/vertical extend. Comments may run over several lines. Deleted and overshoot shots, the unnamed repeats of a deleted leg and shots with no station are left out, and a shot a damaged archive cuts short is counted in the notes; sketches, photos and audio are not brought in. TopoDroid keeps metres; the survey comes in in feet, the unit new surveys use. |

TopoDroid's Survex and Compass exports also import, through the readers above, but the
archive keeps more (every shot of a three-shot leg, splays as taken, flags).

Not read yet: `*include` (import that file on its own), `*fix`, `*equate`, `*entrance`,
`*declination auto`, and Survex diving, cartesian, cylpolar and two-line data. Each is listed
in the notes on the import screen.

Passage sizes are kept as splays because the app records splays, not LRUD. The splays point
square to the passage as the export code works it out, so Walls, Compass and the survey
sheet get the same LRUD back.

## Compass versions

Compass has changed its `.dat` file four times since the 1980s. The shots never changed:
every version writes From, To, length, bearing, inclination, left, up, down and right, in feet and
degrees. What changed is the header, and what the letters after `FORMAT:` say about the rest of the row.

| FORMAT | Files from | What it says | What the app does |
|---|---|---|---|
| none | the 1980s | Nothing. Years have two digits, and the headings may say `DIP` for `INC` | Reads feet and no backsights, and says so |
| 11 letters, `DDDDLRUDLAD` | the 1990s | Units, the notebook's LRUD order, its reading order | No backsights |
| 12 letters, `DDDDLRUDLADB` | by 1997 | A 12th letter: `B` or `C`, two backsight columns follow the nine; `N`, none | Reads them if there |
| 13 letters, `DDDDLRUDLADBF` | from 2013 | A 13th letter: LRUD is at the `F`rom or the `T`o station. `CORRECTIONS2` came with it | Puts LRUD there |
| 15 letters, `DDDDLRUDLAaDdBF` | today | The reading order has the backsights in it and takes five letters, so the backsight letter is now the 14th and the LRUD letter the 15th. `DISCOVERY` and `PREFIX` can follow | The same, from the letters' new places |

So the number of letters tells the versions apart. The letters for the notebook's order never say how
the file is laid out. Where the file leaves something open, the import screen says what was assumed:

- Without a 13th or 15th letter the file doesn't say which station LRUD belongs to. The app takes the
  From station, as Compass does today.
- Without FORMAT, or with a number of letters Compass never wrote (another program's file), the column
  headings decide whether there are backsights.
- A year of two digits is never in the future: 85 is 1985 and 24 is 2024, with a note for 2000 and later.
- `-999` (or `999`, in some old files) is a reading that wasn't taken. It is worked out from the
  other end's, with a note; a shot with no bearing at all is left out, with a note.
- A negative length turns the shot round. A missing cave name, team line or form feed, and an
  end-of-file mark in the middle of a file, do no harm.

Checked with files from 1985 to 2026 against Survex, which reads Compass files itself; the tests are
`CompassLayoutsTest` and `CompassAgainstSurvexTest`, on made-up caves.
