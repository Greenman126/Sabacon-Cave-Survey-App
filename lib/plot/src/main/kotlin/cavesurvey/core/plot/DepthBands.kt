package cavesurvey.core.plot

/**
 * A survey's heights from [top] down to [bottom] in [count] equal bands, for colouring by depth. Band 0 is the
 * highest. A leg that runs through several bands is cut where it passes from one to the next ([split]), so a pitch shows
 * every depth it goes through and not one colour for all of it.
 */
class DepthBands(val top: Double, val bottom: Double, val count: Int = COUNT) {
    /** Whether there is any height to tell apart: under 1 cm everything is one band. */
    val level: Boolean get() = top - bottom < 0.01

    /** How far down [z] is, 0 at the top and 1 at the bottom. */
    fun share(z: Double): Double = if (level) 0.5 else ((top - z) / (top - bottom)).coerceIn(0.0, 1.0)

    fun of(z: Double): Int = (share(z) * count).toInt().coerceAtMost(count - 1)

    /** The share that stands for a whole band, its middle. */
    fun middle(band: Int): Double = (band + 0.5) / count

    /** Gives a line between heights [z0] and [z1] in parts that each lie in one band: how far along each begins and ends, and its band. */
    inline fun split(z0: Double, z1: Double, use: (from: Double, to: Double, band: Int) -> Unit) {
        val a = of(z0); val b = of(z1)
        if (a == b) { use(0.0, 1.0, a); return }
        val step = if (b > a) 1 else -1
        val s0 = share(z0) * count; val s1 = share(z1) * count
        var at = 0.0; var band = a
        while (band != b) {
            val edge = (if (step > 0) band + 1 else band).toDouble()
            val next = ((edge - s0) / (s1 - s0)).coerceIn(at, 1.0)
            if (next > at) use(at, next, band)
            at = next; band += step
        }
        if (at < 1.0) use(at, 1.0, b)
    }

    companion object {
        const val COUNT = 24

        fun of(layout: Layout): DepthBands {
            var top = -Double.MAX_VALUE; var bottom = Double.MAX_VALUE
            for (s in layout.stations.values) { val z = s.at.z; if (z.isFinite()) { if (z > top) top = z; if (z < bottom) bottom = z } }
            return if (top < bottom) DepthBands(0.0, 0.0) else DepthBands(top, bottom)
        }
    }
}
