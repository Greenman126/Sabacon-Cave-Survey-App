package cavesurvey.core

/** Station names for new shots, worked out from the shots so far. */
object Stations {
    private val LETTERS = Regex("^(.*\\d)([a-z]+)$")
    private val NUMBER = Regex("^(.*?)(\\d+)$")

    /**
     * The next leg's stations: from the last leg's to-station, to the next number after it.
     * A backsight (a leg shot back the other way, 3 to 2 after 2 to 3) leaves the surveyor
     * where they were, so it is skipped: after 2 to 3 and 3 to 2 the next leg is 3 to 4.
     */
    fun next(shots: List<Shot>): Pair<String, String> {
        // Look back from the end for the newest leg that isn't a backsight. Usually that is the
        // last leg itself, so this is one pass over the shots with nothing made along the way.
        var i = shots.size - 1
        var skipped: Shot? = null
        while (i >= 0) {
            val s = shots[i]
            if (s.isLeg && !s.deleted) {
                val a = s.from!!.trim(); val b = s.to!!.trim()
                if (!isBacksight(shots, a, b)) return s.to!! to nextName(s.to!!, shots)
                if (skipped == null) skipped = s
                // Step past every shot of this backsight in one go.
                while (i >= 0 && shots[i].let { it.isLeg && !it.deleted && it.from!!.trim() == a && it.to!!.trim() == b ||
                        !it.isLeg || it.deleted }) i--
                continue
            }
            i--
        }
        val last = skipped ?: return "0" to "1"
        return last.to!! to nextName(last.to!!, shots)
    }

    /** Whether legs named [a] to [b] were first shot after a leg [b] to [a], so they are its backsight. */
    private fun isBacksight(shots: List<Shot>, a: String, b: String): Boolean {
        if (a == b) return false
        for (s in shots) {
            if (!s.isLeg || s.deleted) continue
            val f = s.from!!; val t = s.to!!
            if (same(f, a) && same(t, b)) return false
            if (same(f, b) && same(t, a)) return true
        }
        return false
    }

    /** [name] trimmed equals [trimmed], without making a trimmed copy (names are rarely padded). */
    private fun same(name: String, trimmed: String): Boolean {
        if (name == trimmed) return true
        if (name.isEmpty() || (!name[0].isWhitespace() && !name[name.length - 1].isWhitespace())) return false
        return name.trim() == trimmed
    }

    /**
     * "7" gives "8", "A12" gives "A13", "A07" gives "A08", and a name ending in lowercase letters after a number
     * steps the letters instead: "A15a" gives "A15b", "A15z" gives "A15aa", "A15az" gives
     * "A15ba". Skips names already used. Any other name gets a number added ("entrance"
     * gives "entrance1").
     */
    fun nextName(name: String, shots: List<Shot>): String {
        // Usually the first name tried is free, so the first few are looked for one by one; only
        // then is every name gathered into a set, which takes most of the time on a big survey.
        var tried = 0
        val all by lazy(LazyThreadSafetyMode.NONE) {
            HashSet<String>().apply { for (s in shots) { s.from?.let(::add); s.to?.let(::add) } }
        }
        fun used(candidate: String): Boolean =
            if (++tried > 3) candidate in all else shots.any { candidate == it.from || candidate == it.to }
        val letters = LETTERS.find(name)
        if (letters != null) {
            val prefix = letters.groupValues[1]
            var suffix = nextLetters(letters.groupValues[2])
            while (used(prefix + suffix)) suffix = nextLetters(suffix)
            return prefix + suffix
        }
        val m = NUMBER.find(name)
        if (m != null) {
            val prefix = m.groupValues[1]
            val digits = m.groupValues[2]
            // Count on with as many digits as the name had ("A07" gives "A08", "A09" gives "A10"),
            // and with no limit on its size, so a very long number can't overflow.
            var num = java.math.BigInteger(digits) + java.math.BigInteger.ONE
            fun named() = prefix + num.toString().padStart(digits.length, '0')
            while (used(named())) num += java.math.BigInteger.ONE
            return named()
        }
        var n = 1L
        while (used(name + n)) n++
        return name + n
    }

    /** Counts in lowercase letters the way spreadsheet columns do: a, b ... z, aa, ab ... az, ba. */
    internal fun nextLetters(s: String): String {
        val chars = s.toCharArray()
        var i = chars.size - 1
        while (i >= 0) {
            if (chars[i] != 'z') { chars[i] = chars[i] + 1; return String(chars) }
            chars[i] = 'a'
            i--
        }
        return "a" + String(chars)
    }
}
