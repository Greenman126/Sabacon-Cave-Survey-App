package cavesurvey.core.backup

import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.geom.P2
import cavesurvey.core.store.RecordResult
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.store.SurveyInfoFile
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Things that happen to a card, or to the surveys behind it, that must not cost a backup. */
class CardFaultsTest {
    private fun tmp(name: String) = Files.createTempDirectory(name).toFile()
    private val info = SurveyInfo("Upper Passage", LocalDate.parse("2026-12-21"), team = "Ana")
    private val card = FileCardFolder(tmp("card"))
    private val lib = SurveyLibrary(tmp("tablet"))

    private fun shots(s: SurveyFolder, count: Int, length: Double = 5.0) = repeat(count) { k ->
        assertIs<RecordResult.Saved>(s.record(ShotKind.MANUAL, length + k, 10.0 * k, 0.0, from = "$k", to = "${k + 1}"))
    }
    private fun done(r: CardBackup.Result) = assertIs<CardBackup.Result.Done>(r, r.toString())

    @Test
    fun aNewSurveyInTheNameOfADeletedOneNeverGoesOverItsCopy() {
        val backup = CardBackup(card)   // the app runs on all the while
        val old = lib.create(info)
        shots(old, 6)
        lib.setArchived(old.folder, true)
        done(backup.backup(old.folder))
        val copy = File(card.root, "Upper-Passage/shots.log").readBytes()
        lib.deleteArchived(old.folder)

        val new = lib.create(info)
        assertEquals(old.folder, new.folder, "the name is free again on the tablet")
        done(backup.backup(new.folder))
        shots(new, 2, length = 20.0)
        done(backup.backup(new.folder))
        shots(new, 9, length = 30.0)
        val r = done(backup.backup(new.folder))
        assertContentEquals(copy, File(card.root, "Upper-Passage/shots.log").readBytes(), "the deleted survey's last copy")
        assertEquals("Upper-Passage-2", r.dir)
        assertEquals(6, SurveyLibrary(tmp("t")).let { it.open(backup.restore("Upper-Passage", it.root)) }.shots.size)
        assertEquals(11, SurveyLibrary(tmp("t")).let { it.open(backup.restore("Upper-Passage-2", it.root)) }.shots.size)
    }

    @Test
    fun filesDeletedFromTheCardOnAComputerAreCopiedAgain() {
        val s = lib.create(info)
        shots(s, 4)
        done(CardBackup(card).backup(s.folder))
        val dir = File(card.root, "Upper-Passage")
        assertTrue(File(dir, "shots.log").delete())
        File(dir, "survey.svx").writeText("")   // cut off, as after a card pulled out
        done(CardBackup(card).backup(s.folder))
        for (name in listOf("shots.log", "survey.svx", "survey.txt")) assertContentEquals(File(s.folder, name).readBytes(), File(dir, name).readBytes(), name)
        assertEquals(listOf("Upper-Passage"), card.root.list()!!.toList())
    }

    @Test
    fun aDamagedNoteOfWhatWasCopiedDoesNotStartASecondFolder() {
        val s = lib.create(info)
        shots(s, 4)
        done(CardBackup(card).backup(s.folder))
        val note = File(card.root, "Upper-Passage/${CardBackup.MANIFEST}")
        for (break_ in listOf<() -> Unit>({ note.writeText("# cave-survey card") }, { note.delete() })) {
            break_()
            shots(s, 1, length = 40.0)
            assertEquals("Upper-Passage", done(CardBackup(card).backup(s.folder)).dir)
            assertEquals(listOf("Upper-Passage"), card.root.list()!!.toList())
        }
        // Another survey of the name still gets a folder of its own.
        note.delete()
        val other = SurveyLibrary(tmp("other")).create(info)
        shots(other, 3, length = 90.0)
        assertEquals("Upper-Passage-2", done(CardBackup(card).backup(other.folder)).dir)
    }

    @Test
    fun oneFileTheTabletCannotReadDoesNotKeepTheRestFromTheCard() {
        val bad = lib.create(info)
        shots(bad, 3)
        val good = lib.create(SurveyInfo("Lower Series", LocalDate.parse("2026-12-20")))
        shots(good, 3)
        val sketches = File(bad.folder, "sketches").also { it.mkdirs() }
        File(sketches, "plan-1.svg").writeText("<svg/>")
        val unreadable = File(sketches, "plan-2.log").apply { writeText("x") }
        // Whoever may read every file (a test run as root) only sees that nothing else goes wrong.
        val stops = unreadable.setReadable(false) && !unreadable.canRead()
        val r = CardBackup(card).backupAll(lib.root)
        assertEquals(2, r.size, "every survey had its turn")
        for (name in listOf("Upper-Passage", "Lower-Series")) assertTrue(File(card.root, "$name/shots.log").isFile, name)
        assertTrue(File(card.root, "Upper-Passage/sketches/plan-1.svg").isFile)
        if (stops) {
            val f = r.filterIsInstance<CardBackup.Result.Failed>().single()
            assertTrue(f.local && "plan-2.log" in f.problem.detail, f.toString())
            CardBackup(card).let { it.backup(bad.folder); card.ops.clear(); it.backup(bad.folder) }
            assertTrue(card.ops.isEmpty(), "what did get there isn't written again each time: ${card.ops}")
        }
        unreadable.setReadable(true)
    }

    /**
     * A sketch is a drawing and the strokes made since. A card that takes one and not the other must
     * still give back a whole drawing, of some moment, with nothing missing from the middle.
     */
    @Test
    fun aCardThatFillsUpBetweenASketchsTwoFilesGivesBackAWholeDrawing() {
        val s = lib.create(info)
        shots(s, 2)
        val renderer = SketchRenderer()
        val sketch = SketchStore.open(s.folder, SketchView.PLAN)
        var drawn = 0
        fun draw(count: Int) = repeat(count) {
            drawn++
            sketch.commit(listOf(SketchOp.Add(LineItem(sketch.newId(), "wall", Ink(), listOf(Node(P2(drawn.toDouble(), 0.0)), Node(P2(drawn.toDouble(), 3.0)))))))
            if (sketch.snapshotDue) sketch.snapshot(renderer)
        }
        val backup = CardBackup(card)
        fun check(what: String) {
            val to = SurveyLibrary(tmp("t"))
            val got = SketchStore.read(backup.restore("Upper-Passage", to.root), SketchView.PLAN).orEmpty().map { it.id }
            assertEquals((1L..got.size).toList(), got, "$what: a stroke is missing from the middle")
        }
        for (failing in listOf("plan-1.svg.new", "plan-1.log.new", null, "plan-1.svg.new", "plan-1.svg.new", "plan-1.log.new")) {
            draw(170)   // three snapshots and some strokes
            card.failNext = { op, path -> failing != null && op == "create" && path.endsWith(failing) }
            backup.backup(s.folder)
            card.failNext = null
            check("$failing at $drawn strokes")
        }
        done(backup.backup(s.folder))
        val whole = SurveyLibrary(tmp("t")).let { SketchStore.read(backup.restore("Upper-Passage", it.root), SketchView.PLAN)!! }
        assertEquals(drawn, whole.size)
    }

    @Test
    fun aSwapCutShortIsFinishedEvenWhenNothingElseChanged() {
        val s = lib.create(info)
        shots(s, 3)
        done(CardBackup(card).backup(s.folder))
        val dir = File(card.root, "Upper-Passage")
        assertTrue(File(dir, "survey.txt").renameTo(File(dir, "survey.txt.new")))
        done(CardBackup(card).backup(s.folder))
        assertContentEquals(File(s.folder, SurveyInfoFile.NAME).readBytes(), File(dir, "survey.txt").readBytes())
        assertTrue(card.root.walkTopDown().none { it.name.endsWith(CardBackup.NEW) })
    }
}
