package cavesurvey.core.plot

/**
 * A survey's heights from [top] down to [bottom] in [count] equal bands, for colouring by depth. Band 0 is the
 * highest.
 */
class DepthBands(val top: Double, val bottom: Double, val count: Int = COUNT) {
    /** Whether there is any height to tell apart: under 1 cm everything is one band. */
    val level: Boolean get() = top - bottom < 0.01

    /** How far down [z] is, 0 at the top and 1 at the bottom. */
    fun share(z: Double): Double = if (level) 0.5 else ((top - z) / (top - bottom)).coerceIn(0.0, 1.0)

    fun of(z: Double): Int = (share(z) * count).toInt().coerceAtMost(count - 1)

    /** The share that stands for a whole band, its middle. */
    fun middle(band: Int): Double = (band + 0.5) / count

    companion object {
        const val COUNT = 24

        fun of(layout: Layout): DepthBands {
            var top = -Double.MAX_VALUE; var bottom = Double.MAX_VALUE
            for (s in layout.stations.values) { val z = s.at.z; if (z.isFinite()) { if (z > top) top = z; if (z < bottom) bottom = z } }
            return if (top < bottom) DepthBands(0.0, 0.0) else DepthBands(top, bottom)
        }
    }
}
