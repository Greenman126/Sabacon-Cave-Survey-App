package cavesurvey.app

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.PaintingStyle
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import cavesurvey.core.export.MapPicture
import cavesurvey.core.export.PictureMaker
import cavesurvey.core.export.PicturePainter
import cavesurvey.core.geom.P2
import cavesurvey.core.geom.Path2

/** Draws a map picture into memory, without a screen, and gives it as a PNG file. Good on any thread. */
fun pictureMaker(fonts: FontFamily.Resolver): PictureMaker = PictureMaker { p ->
    val image = ImageBitmap(p.width, p.height)
    paintMap(p, image, fonts)
    png(image)
}

internal fun paintMap(picture: MapPicture, on: ImageBitmap, fonts: FontFamily.Resolver) = picture.paint(MapPainter(Canvas(on), fonts))

private class MapPainter(private val canvas: Canvas, fonts: FontFamily.Resolver) : PicturePainter {
    // A density of 1, so sizes are the picture's own pixels whatever the device's screen is.
    private val measurer = TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr, cacheSize = 0)
    private val paint = Paint()

    override fun fill(path: Path2, argb: Int) {
        paint.color = Color(argb); paint.style = PaintingStyle.Fill; paint.pathEffect = null
        canvas.drawPath(composePath(path, 1f), paint)
    }

    override fun line(path: Path2, argb: Int, width: Double, dash: DoubleArray?) {
        paint.color = Color(argb); paint.style = PaintingStyle.Stroke
        paint.strokeWidth = width.toFloat(); paint.strokeCap = StrokeCap.Round; paint.strokeJoin = StrokeJoin.Round
        paint.pathEffect = dash?.takeIf { it.size >= 2 }?.let { d -> PathEffect.dashPathEffect(FloatArray(d.size) { d[it].toFloat() }) }
        canvas.drawPath(composePath(path, 1f), paint)
    }

    private fun measure(text: String, size: Double, bold: Boolean, argb: Int = 0xff000000.toInt()) = measurer.measure(text,
        TextStyle(color = Color(argb), fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), softWrap = false, maxLines = 1)

    override fun width(text: String, size: Double, bold: Boolean): Double = measure(text, size, bold).size.width.toDouble()

    override fun text(text: String, at: P2, size: Double, argb: Int, side: Int, bold: Boolean, angle: Double) {
        val t = measure(text, size, bold, argb)
        canvas.save()
        canvas.translate(at.x.toFloat(), at.y.toFloat())
        if (angle != 0.0) canvas.rotate(angle.toFloat())
        val from = Offset(-t.size.width * (side + 1) / 2f, -t.size.height / 2f)
        canvas.translate(from.x, from.y)
        TextPainter.paint(canvas, t)
        canvas.restore()
    }
}
