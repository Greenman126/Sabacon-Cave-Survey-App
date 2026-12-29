# SD card backup

A copy of every survey kept on the SD card, updated as you go, so a dead or lost tablet
doesn't lose a trip. The surveys in `Documents/CaveSurvey` stay the real record; the card
only ever gets copies.

## Setting it up

Surveys screen › **SD card** › **Pick the SD card**. Android's folder picker opens at the
card (open its side menu if it shows something else); tap **Select** or **Use this folder**.
Writing to a removable card on Android 9 and later is only allowed in a folder picked this
way (the Storage Access Framework), and Android lets the app keep writing there after a
restart. The copies go in a `CaveSurvey` folder inside the picked folder.

If the picked folder is on the tablet's own storage the dialog says so, since that copy would
die with the tablet.

## When copies are made

- The open survey is looked at every 5 seconds and what changed is copied: a shot reaches the
  card within about 5 seconds.
- When a survey is closed, and when the app leaves the screen, the card is brought to exactly
  the same files as the tablet.
- Every survey is brought up to date the same way at start-up, so changes made while the card
  was out are copied once it is back.

### Writing little while shooting

`shots.log` grows with every shot, and writing a long one again each time is slow and hard on a
card. So once it is over 32 kB, the open survey's new lines go into a small file beside the last
whole copy, `shots.log.more`, and only that is written again. When it holds an eighth of the log
(16 kB at least, 64 kB at most), and whenever the survey is closed or the app leaves the screen,
the whole log is written and the small file goes. Meanwhile a `survey.svx` over 32 kB is copied every
5 minutes at most: it is worked out from `shots.log`, and the app makes it again on opening.

In a test that adds 100 legs to a survey of 3,000 shots, the card gets 5 MB written instead of 76.

No file on the card is ever added to in place. Doing that would write even less, but a card pulled out
at that moment can damage the block being written, and with it shots that were safe before.

The copying runs on its own low-priority thread and only reads the survey folders, so it never
holds up saving a shot and can't change the tablet's copy. Only changed files are written
(`card-backup.txt` records each file's size, time and checksum).

## On the card

    CaveSurvey/
      Upper-Passage/
        survey.txt  shots.log  survey.svx  sketches/...   the same files as on the tablet
        card-backup.txt                                   what was copied, and from which survey
        shots.log.more                                    only while shooting: the newest lines of shots.log

The tablet's own `backups/` folder (older copies and zips) is not copied. A computer can read
the card directly: `survey.svx` opens in Survex and the sketches' SVG files in a browser. If a
`shots.log.more` is there, its lines belong at the end of `shots.log`; **Restore** puts them there, and brings them
back even when `shots.log` itself was deleted from the card.

## Keeping the card copy whole

- A file is replaced by writing `name.new` in full, then deleting `name`, then renaming. At
  every moment the card holds one whole copy (`name`, or `name.new` alone if the tablet died
  between the delete and the rename). The next copy finishes such a swap before anything else.
- `shots.log.more` names the whole copy it follows on from, by length and checksum. The app reads that
  copy back from the card once before it builds on it, and writes it whole again if it isn't right.
- The first time a card folder is used after connecting, its files are looked over. One that is gone or
  cut short, say deleted on a computer, is copied again.
- A sketch's SVG goes before its log, and both are of one moment, so a copy that stops between them
  still gives back a whole drawing.
- Nothing on the card is deleted except its own old copies, so a backup of an earlier trip
  stays there even after the survey is gone from the tablet.
- A card folder is only written for the survey it was made for. `shots.log` is only ever added
  to, so the same survey's `shots.log` always starts with what was copied. A different survey
  with the same name (a new tablet and the same card, or a survey made after the first was
  deleted) gets its own folder, `Upper-Passage-2`. If `card-backup.txt` is damaged, the
  `shots.log` on the card says whose folder it is.
  Two surveys with no shots yet are told apart by their date.

## Card missing, full or locked

The backup pauses and the Surveys screen says so; the open survey shows one notice when it
first happens. Nothing else changes: surveys carry on saving on the tablet. While paused the
app looks for the card every 30 seconds and catches everything up once it is back.

A full card keeps its last good copy. When the card says how much room it has, nothing is
written without 1 MB spare; otherwise a failed write's half copy is removed. With no room for a whole
new `shots.log` beside the old one, the new lines alone still go on.

A file on the tablet that can't be read is reported, and doesn't keep the other files or surveys
from being copied.

## Restoring

Surveys screen › **SD card** › **Restore a survey** lists the surveys on the card with their
date, number of readings and when they were last copied; ones already on this tablet say so.
**Restore** copies the survey into a new folder in `Documents/CaveSurvey`: it is built in a
hidden `.restoring` folder and moved into place in one step, and it never replaces a folder
that is there (a second copy gets `-2`). The restored survey then opens through the normal
checks, and its next backups carry on in the same card folder.

On a new tablet: put the card in, install the app, pick the same card, then restore.

## Code

- `lib/backup/.../backup/CardBackup.kt`: copying, the safe swap, matching surveys to card folders,
  listing and restoring. Plain Kotlin, tested in `CardBackupTest` against a card made of
  plain files that can be pulled out, filled up or made to fail mid-write (including 300
  rounds of random failures). `CardWhileShootingTest` does the same to a long survey while it is
  shot, 250 rounds, restoring from the card alone after each; `CardFaultsTest` has the rest.
- `app/.../backup/SafCardFolder.kt`: the card through `DocumentsContract`.
- `app/.../backup/CardBackupController.kt`: the thread, the timing and the status.
- `app/.../backup/CardBackupUi.kt`: the Surveys screen line and the dialog.

To try on a real tablet: picking the card in the Tab Active2's picker, pulling the card with a
survey open (and putting it back), a nearly full card, and restoring onto a second device.
