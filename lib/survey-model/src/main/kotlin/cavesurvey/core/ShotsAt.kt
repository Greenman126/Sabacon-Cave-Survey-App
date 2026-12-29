package cavesurvey.core

/** Which shots to look at alone: every shot at [station], or with [other] only the leg between the two. */
data class ShotsAt(val station: String, val other: String? = null) {
    private val a = station.trim()
    private val b = other?.trim()

    fun has(s: Shot): Boolean {
        val from = s.from?.trim(); val to = s.to?.trim()?.ifEmpty { null }
        return if (b == null) from == a || to == a else (from == a && to == b) || (from == b && to == a)
    }

    fun has(row: ShotRow): Boolean = when (row) {
        is ShotRow.Single -> has(row.shot)
        is ShotRow.Leg -> has(row.shots.first())
    }

    /** "Shots at 4: 3 legs, 6 splays", counting a leg once however often it was shot. */
    fun inWords(shots: List<Shot>): String {
        val here = shots.filter { !it.deleted && has(it) }
        if (b != null) return "Leg $a to $b: ${here.size} ${if (here.size == 1) "shot" else "shots"}"
        val legs = here.filter { it.isLeg }.map { setOf(it.from!!.trim(), it.to!!.trim()) }.distinct().size
        val splays = here.count { it.isSplay }
        return "Shots at $a: $legs ${if (legs == 1) "leg" else "legs"}, $splays ${if (splays == 1) "splay" else "splays"}"
    }
}
