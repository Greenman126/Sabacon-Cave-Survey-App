package cavesurvey.core.sketch

import cavesurvey.core.FormatException
import cavesurvey.core.geom.P2
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.fail

/** Sketch edge cases: lost legs, numbers that aren't numbers, and hit tests against the slow answer. */
class SketchEdgeTest {
    /** A symbol whose leg was deleted keeps its angle on the page when it is tied to another leg. */
    @Test
    fun aSymbolWhoseLegWentKeepsItsAngle() {
        val old = LegFrames(listOf(LegFrame(1, P2(0.0, 0.0), P2(10.0, 0.0))))
        val item = anchorItem(PointItem(1, "stalactite", Ink(), Node(P2(5.0, 1.0)), angle = 30.0), old) as PointItem
        val now = LegFrames(listOf(LegFrame(2, P2(0.0, 0.0), P2(0.0, 10.0))))
        val moved = Relayout.compute(listOf(item), now).changes.single().second as PointItem
        assertEquals(30.0, moved.angle, 1e-9)
        assertEquals(true, moved.review)
    }

    @Test
    fun notANumberInASketchFileIsRefused() {
        for (bad in listOf("kind=line id=1 sym=wall w=NaN pts=0,0;1,1",
                "kind=line id=1 sym=wall w=2 peak=Infinity pts=0,0;1,1",
                "kind=point id=1 sym=x w=2 ang=NaN pts=0,0",
                "kind=point id=1 sym=x w=2 sc=Infinity pts=0,0",
                "kind=point id=1 sym=x w=2 la=-Infinity pts=0,0",
                "kind=area id=1 sym=water w=2 op=NaN pts=0,0;1,1;1,0",
                // A point's ties to its legs too: these were still let through after the first fix.
                "kind=point id=1 sym=x w=2 pts=0,0@4:NaN:0:1",
                "kind=point id=1 sym=x w=2 pts=0,0@4:0:0:1|5:0:Infinity:1")) {
            try { ItemCodec.decode(bad); fail("read $bad") } catch (_: FormatException) {}
        }
    }

    private fun randomItems(r: Random, n: Int): List<SketchItem> = (1..n).map { id ->
        var p = P2(r.nextDouble(0.0, 50.0), r.nextDouble(0.0, 50.0))
        when (r.nextInt(3)) {
            0 -> LineItem(id.toLong(), listOf("wall", "pit", "slope", "nope").random(r), Ink(), (0 until r.nextInt(2, 12)).map {
                p = P2(p.x + r.nextDouble(-1.0, 1.0), p.y + r.nextDouble(-1.0, 1.0)); Node(p, if (r.nextBoolean()) P2(p.x + 0.2, p.y) else null, if (r.nextBoolean()) P2(p.x, p.y + 0.2) else null)
            })
            1 -> AreaItem(id.toLong(), listOf("water", "bedrock", "sand").random(r), Ink(), (0 until 5).map { Node(P2(p.x + r.nextDouble(-2.0, 2.0), p.y + r.nextDouble(-2.0, 2.0))) })
            else -> PointItem(id.toLong(), listOf("stalactite", "label", "column", "unknown-thing", "u:ceiling-height").random(r), Ink(),
                Node(p), angle = r.nextDouble(0.0, 360.0), scale = r.nextDouble(0.3, 4.0), text = if (r.nextBoolean()) "T${r.nextInt(100)}" else null)
        }
    }

    /** The quick nearest-item search gives exactly what measuring every item gives. */
    @Test
    fun nearestIsTheSlowAnswer() {
        val r = Random(5)
        val renderer = SketchRenderer()
        repeat(40) {
            val items = randomItems(r, r.nextInt(1, 60))
            repeat(20) {
                val q = P2(r.nextDouble(-5.0, 55.0), r.nextDouble(-5.0, 55.0))
                val within = listOf(0.2, 1.0, Double.POSITIVE_INFINITY).random(r)
                val slow = items.minByOrNull { renderer.distance(it, q) }?.takeIf { renderer.distance(it, q) <= within }
                assertSame(slow, renderer.nearest(items, q, within))
            }
        }
    }

    /** A point symbol's distance: 0 inside what it draws, else the distance to its place. */
    @Test
    fun pointDistanceFollowsWhatIsDrawn() {
        val r = Random(6)
        val renderer = SketchRenderer()
        repeat(300) {
            val item = randomItems(r, 30).filterIsInstance<PointItem>().firstOrNull() ?: return@repeat
            val b = renderer.bounds(item)
            repeat(30) {
                val q = P2(item.at.p.x + r.nextDouble(-2.0, 2.0), item.at.p.y + r.nextDouble(-2.0, 2.0))
                val want = if (b?.contains(q) == true) 0.0 else item.at.p.distance(q)
                assertEquals(want, renderer.distance(item, q), 0.0)
            }
        }
    }
}
