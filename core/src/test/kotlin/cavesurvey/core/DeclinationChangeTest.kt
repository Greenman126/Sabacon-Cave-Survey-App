package cavesurvey.core

import cavesurvey.core.geom.P2
import cavesurvey.core.plot.SimpleTraverse
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.Relayout
import cavesurvey.core.sketch.SketchPlacement
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.sketch.anchorItem
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import kotlin.math.atan2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The date and declination given after the survey was made: positions and sketch turn, readings don't. */
class DeclinationChangeTest {
    @Test
    fun theSurveyTurnsAndTheReadingsStay() {
        val dir = File(Files.createTempDirectory("decl").toFile(), "S")
        val s = SurveyFolder.create(dir, SurveyInfo("S", LocalDate.parse("2026-12-21"), lengthUnit = "feet"))
        s.record(ShotKind.SHOT, 30.0, 90.0, 0.0, from = "1", to = "2")
        s.record(ShotKind.SHOT, 20.0, 45.0, -10.0, from = "2", to = "3")
        val before = s.shots
        val log = File(dir, SurveyFolder.LOG).readBytes()
        val was = SketchPlacement.place(SketchView.PLAN, s.info, s.shots, null).frames
        val wall = anchorItem(LineItem(1, "wall", Ink(), listOf(Node(P2(1.0, -1.0)), Node(P2(8.0, -1.0)))), was) as LineItem

        s.updateInfo(s.info.copy(date = LocalDate.parse("2026-12-19"), declination = -7.5))

        assertTrue(log.contentEquals(File(dir, SurveyFolder.LOG).readBytes()), "shots.log isn't touched")
        assertEquals(before, s.shots)
        val at = SimpleTraverse.layout(s.info, s.shots).stations.getValue("2").at
        assertEquals(82.5, Math.toDegrees(atan2(at.x, at.y)), 1e-9)
        val svx = File(dir, SurveyFolder.SVX).readText()
        assertTrue("*declination -7.5 degrees" in svx && "*date 2026.12.19" in svx)

        // The sketch turns with its leg, once the person says so: it is far more than 5 cm.
        val now = SketchPlacement.place(SketchView.PLAN, s.info, s.shots, null).frames
        val change = Relayout.compute(listOf(wall), now)
        assertTrue(change.needsPreview)
        val moved = change.changes.single().second as LineItem
        assertEquals(wall.nodes[0].p.distance(wall.nodes[1].p), moved.nodes[0].p.distance(moved.nodes[1].p), 0.02)

        val again = SurveyFolder.open(dir)
        assertEquals(-7.5, again.info.declination); assertEquals(LocalDate.parse("2026-12-19"), again.info.date)
        again.updateInfo(again.info.copy(declination = null))
        assertEquals(was.frames.map { it.b }, SketchPlacement.place(SketchView.PLAN, again.info, again.shots, null).frames.frames.map { it.b }, "and back")
    }
}
