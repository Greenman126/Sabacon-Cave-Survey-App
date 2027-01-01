package cavesurvey.core.bench

import cavesurvey.core.ShotKind
import cavesurvey.core.SurveyInfo
import cavesurvey.core.geom.P2
import cavesurvey.core.sketch.Ink
import cavesurvey.core.sketch.LineItem
import cavesurvey.core.sketch.Node
import cavesurvey.core.sketch.PointItem
import cavesurvey.core.sketch.SketchOp
import cavesurvey.core.sketch.SketchPlacement
import cavesurvey.core.sketch.SketchRenderer
import cavesurvey.core.sketch.SketchStore
import cavesurvey.core.sketch.SketchView
import cavesurvey.core.store.SurveyFolder
import java.io.File
import java.time.LocalDate
import kotlin.random.Random
import kotlin.test.Test

/**
 * A made-up survey of a day's size, for tools/speed to open on a real Android: 80 legs of three shots, four splays
 * a station and a plan sketch of some 400 items. Written only when asked:
 * `./gradlew :core:test --tests '*SpeedSurvey*' -Dspeed.survey=<folder>`.
 */
class SpeedSurvey {
    @Test
    fun write() {
        val to = System.getProperty("speed.survey")?.takeIf { it.isNotEmpty() } ?: return
        val dir = File(to, "Speed-test")
        val r = Random(7)
        val survey = SurveyFolder.create(dir, SurveyInfo("Speed test", LocalDate.parse("2026-12-21"), lengthUnit = "feet"))
        var az = 60.0
        for (i in 1..80) {
            az = (az + r.nextDouble(-45.0, 45.0) + 360) % 360
            val inc = r.nextDouble(-12.0, 10.0)
            repeat(3) { survey.record(ShotKind.MANUAL, 20 + r.nextDouble(0.0, 0.05), az, inc, from = "$i", to = "${i + 1}") }
            repeat(4) { k -> survey.record(ShotKind.SCAN, r.nextDouble(2.0, 9.0), (az + 90 * k) % 360, r.nextDouble(-20.0, 20.0), from = "${i + 1}") }
        }
        val at = SketchPlacement.place(SketchView.PLAN, survey.info, survey.shots, null, null).centreline.stations.map { it.second }
        val store = SketchStore.open(dir, SketchView.PLAN)
        val lines = listOf("wall", "wall", "floor-step", "u:user", "contour")
        val points = listOf("blocks", "stalactite", "sand", "debris")
        val ops = at.windowed(2).flatMap { (a, b) ->
            val d = b - a; val side = P2(-d.y, d.x) * (1 / d.length)
            lines.mapIndexed { n, symbol ->
                val off = listOf(1.8, -1.8, 0.6, -0.8, 1.1)[n]
                val nodes = (0..8).map { k -> Node(a + d * (k / 8.0) + side * (off + r.nextDouble(-0.3, 0.3))) }
                SketchOp.Add(LineItem(store.newId(), symbol, Ink(), nodes))
            } + SketchOp.Add(PointItem(store.newId(), points[r.nextInt(points.size)], Ink(), Node(a + d * 0.5 + side * r.nextDouble(-1.0, 1.0))))
        }
        store.commit(ops)
        store.snapshot(SketchRenderer())
    }
}
