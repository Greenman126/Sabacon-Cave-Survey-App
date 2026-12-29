package cavesurvey.core.pdf

import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2
import cavesurvey.core.geom.Seg
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every PDF the writer makes must be one a reader can open: objects where the xref says, lengths right. */
class PdfTest {
    companion object {
        /** Checks the file's structure the way a reader finds its way round it. */
        fun checkStructure(bytes: ByteArray) {
            val text = String(bytes, Charsets.ISO_8859_1)
            assertTrue(text.startsWith("%PDF-1."), "no header")
            assertTrue(text.endsWith("%%EOF\n"), "no end")
            val startXref = text.substringAfterLast("startxref\n").substringBefore('\n').trim().toInt()
            assertTrue(text.startsWith("xref\n", startXref), "startxref doesn't point at the xref")
            val lines = text.substring(startXref).lines()
            val count = lines[1].split(' ')[1].toInt()
            for (i in 1 until count) {
                val offset = lines[2 + i].substring(0, 10).toInt()
                assertTrue(text.startsWith("$i 0 obj\n", offset), "object $i is not at $offset")
            }
            // Each stream is as long as its /Length says.
            Regex("<< /Length (\\d+) >>\nstream\n").findAll(text).forEach { m ->
                val len = m.groupValues[1].toInt()
                val start = m.range.last + 1
                assertTrue(text.startsWith("\nendstream", start + len), "stream length wrong at $start")
            }
        }
    }

    @Test
    fun oddTextAndNumbersStillMakeAGoodFile() {
        val r = Random(4)
        val texts = listOf("(unbalanced", "back\\slash)", "洞窟 🦇", "€…—", "", "tab\there", "\u0000\u0001")
        repeat(40) {
            val pdf = Pdf()
            repeat(r.nextInt(0, 4)) {
                val page = if (r.nextBoolean()) pdf.page() else pdf.page(792.0, 612.0)
                repeat(r.nextInt(0, 30)) {
                    val x = listOf(r.nextDouble(-1e6, 1e6), Double.NaN, Double.POSITIVE_INFINITY, 0.0, -0.0).random(r)
                    when (r.nextInt(5)) {
                        0 -> page.text(x, r.nextDouble(0.0, 700.0), texts.random(r), r.nextDouble(1.0, 30.0))
                        1 -> page.line(x, 1.0, 2.0, x, r.nextDouble(0.0, 5.0), Pdf.BLACK)
                        2 -> page.path(Path2(listOf(Seg.MoveTo(P2(x, 3.0)), Seg.CubicTo(P2(1.0, 2.0), P2(3.0, x), P2(5.0, 5.0)), Seg.Close)),
                            fill = Pdf.Colour(0.5, 0.5, 0.5), opacity = r.nextDouble(-1.0, 2.0), dash = doubleArrayOf(1.0, 2.0))
                        3 -> page.circle(x, 10.0, r.nextDouble(0.0, 50.0), 1.0, Pdf.BLACK)
                        else -> page.textCentred(x, 30.0, texts.random(r), 12.0)
                    }
                }
            }
            val bytes = pdf.bytes(texts.random(r), "Cave Survey (test) \\")
            checkStructure(bytes)
            val s = String(bytes, Charsets.ISO_8859_1)
            assertTrue("NaN" !in s && "Infinity" !in s, "a number that isn't one reached the file")
        }
    }

    @Test
    fun textWidthsAreNeverNegativeAndGrowWithText() {
        for (f in Pdf.Font.entries) {
            assertEquals(0.0, f.width("", 12.0))
            var prev = 0.0
            for (s in listOf("a", "ab", "ab洞", "ab洞°…")) { val w = f.width(s, 12.0); assertTrue(w > prev); prev = w }
        }
    }

    /** This library's own copy of the number writer, against Java's. */
    @Test
    fun numbersAreRoundedAsJavaDoes() {
        val r = Random(9)
        repeat(50_000) {
            val d = r.nextInt(0, 6)
            val v = if (it % 2 == 0) r.nextDouble(-2000.0, 2000.0) else (r.nextInt(-90_000, 90_000) + 0.5) / Math.pow(10.0, d.toDouble())
            assertEquals(String.format(java.util.Locale.ROOT, "%.${d}f", v), PdfDecimals.fixed(v, d), "$v to $d places")
        }
    }
}
