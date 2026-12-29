package cavesurvey.core.importer

import cavesurvey.core.Lengths
import cavesurvey.core.ShotFlag
import cavesurvey.core.SurveyInfo
import cavesurvey.core.formats.AppName
import cavesurvey.core.formats.CompassExport
import java.time.LocalDate
import kotlin.math.abs

/**
 * Reads a Compass survey data file (.dat), whichever version of Compass wrote it. A file holds one
 * or more surveys, separated by a form feed; each becomes its own survey in the app, named by its
 * SURVEY NAME and with its date, team and declination.
 *
 * Every version keeps lengths in decimal feet and angles in degrees, whatever the FORMAT line says
 * the notebook used, and starts each row with the same nine columns. What changed is the header,
 * and what the FORMAT letters say about the rest of the row: see [layout]. Header items are found
 * by their labels, so it doesn't matter which of them a file has.
 *
 * Surveys whose notebook was in metres come in as metres, the rest as feet. Backsights become
 * shots taken back the other way, LRUD becomes four splays per station, and the CORRECTIONS are
 * applied to the readings.
 *
 * Whatever is assumed, changed or left out is said in the survey's notes, the assumptions first.
 */
object CompassImport {
    /** Bearings and inclinations this far out mean "not taken": Compass writes -999, some old files 999. */
    private const val NOT_TAKEN = 600.0
    private const val VERTICAL = 1e-9
    /** The dates that programs store when none was entered. */
    private val NO_DATE = setOf(LocalDate.of(1900, 1, 1), LocalDate.of(1901, 1, 1))

    /**
     * Reads the surveys in [text]. [closed] is for Compass's own loop-closed copy of a file (.clp),
     * whose readings already have the corrections in them.
     */
    fun read(text: String, fileName: String, closed: Boolean = false): List<ImportedSurvey> {
        val empty = ArrayList<String>()
        val surveys = surveys(text).mapNotNull { survey(it, fileName, closed, empty) }
        if (empty.isEmpty() || surveys.isEmpty()) return surveys
        val left = if (empty.size == 1) "A survey in this file with no shots was left out: ${empty[0]}."
            else "${empty.size} surveys in this file with no shots were left out: ${some(empty)}."
        return listOf(surveys[0].copy(notes = surveys[0].notes + left)) + surveys.drop(1)
    }

    /**
     * The lines of each survey. A form feed ends a survey, but old files can lack one, so a
     * SURVEY NAME line further on starts the next survey too, with the cave's name on the line
     * before it. The end-of-file mark of DOS (Ctrl-Z) means nothing here: files joined by plain
     * copying have one in the middle.
     */
    private fun surveys(text: String): List<List<String>> {
        val out = ArrayList<List<String>>()
        for (part in text.replace("\u001a", "").split('\u000c')) {
            val lines = part.split('\n').map { it.trimEnd('\r') }
            val names = lines.indices.filter { starts(lines[it], "SURVEY NAME:") }
            val first = names.mapIndexed { k, at -> if (k == 0) 0 else if (row(lines[at - 1], false) == null) at - 1 else at }
            if (first.isEmpty()) out += lines
            for (k in first.indices) out += lines.subList(first[k], maxOf(first[k], first.getOrElse(k + 1) { lines.size }))
        }
        return out
    }

    /** What the header says about the rows, and what had to be assumed because it doesn't say. */
    private class Layout(val metres: Boolean, val backsights: Boolean, val lrudAt: Char?, val assumed: String?)

    /**
     * Compass has written the FORMAT letters in four lengths, and at first none at all:
     *
     * - no FORMAT: the oldest files. No backsights; nothing says what the notebook used.
     * - 11 letters: bearing, length, passage and inclination units, the order of the four passage
     *   sizes, and the order of the three readings. No backsights.
     * - 12 letters: a last letter for backsights: B, or C where Compass shows them turned round, puts
     *   two more numbers in each row; N doesn't.
     * - 13 letters: one more, for the station the passage sizes belong to, F(rom) or T(o).
     * - 15 letters: the order of the readings grew to five with the backsights in it, which moves the
     *   backsight letter from 12th to 14th and the passage letter from 13th to 15th.
     *
     * The orders are only how the notebook was laid out, never how the file is. Compass takes any
     * other length as having no backsights. Such a file is another program's, so here its column
     * headings ([heading], in capitals) decide, as they do without a FORMAT.
     */
    private fun layout(format: String?, heading: String): Layout {
        val f = format?.uppercase() ?: ""
        val letter = when (f.length) { 12, 13 -> f[11]; 15 -> f[13]; else -> 'N' }
        val known = f.length in setOf(11, 12, 13, 15)
        val backsights = if (known) letter == 'B' || letter == 'C' else "AZM2" in heading && "INC2" in heading
        val read = if (backsights) "with backsights, which its column headings name" else "with no backsights"
        return Layout(
            metres = f.getOrNull(1) == 'M',
            backsights = backsights,
            lrudAt = if (f.length == 13 || f.length == 15) f.last().takeIf { it == 'F' || it == 'T' } else null,
            assumed = when {
                known -> null
                f.isEmpty() -> "It has no FORMAT line, like the oldest Compass files, so it was read as feet, $read."
                else -> "Its FORMAT line has ${f.length} letters, and Compass writes 11, 12, 13 or 15. It was read $read."
            },
        )
    }

    private fun survey(lines: List<String>, fileName: String, closed: Boolean, empty: MutableList<String>): ImportedSurvey? {
        val nameAt = lines.indexOfFirst { starts(it, "SURVEY NAME:") }
        if (nameAt < 0) {
            lines.firstOrNull { it.isNotBlank() }?.let { empty += "a part with no SURVEY NAME line (${it.trim().take(40)})" }
            return null
        }
        val assumed = ArrayList<String>()
        val notes = ArrayList<String>()
        val cave = lines.subList(0, nameAt).firstOrNull { it.isNotBlank() }?.trim() ?: ""
        var name = ""
        var date: LocalDate? = null
        var comment = ""
        var team = ""
        var header = ""
        var heading = ""
        var rowsAt = nameAt + 1
        var i = nameAt
        while (i < lines.size) {
            val l = lines[i].trim()
            when {
                starts(l, "SURVEY NAME:") -> name = l.substring(12).trim()
                starts(l, "SURVEY DATE:") -> {
                    val at = l.uppercase().indexOf("COMMENT:")
                    val datePart = if (at >= 0) l.substring(12, at) else l.substring(12)
                    if (at >= 0) comment = l.substring(at + 8).trim()
                    val read = parseDate(datePart)
                    date = read
                    if (read == null) notes += "Couldn't read the date \"${datePart.trim()}\"."
                    // 24 could be 1924 as well. 85 can only be 1985.
                    else if (read.year >= 2000 && "${read.year}" !in datePart) assumed += "The year is written with two digits and was read as ${read.year}."
                }
                starts(l, "SURVEY TEAM:") -> {
                    // The team is on the next line, empty if there was none.
                    team = l.substring(12).trim()
                    val next = lines.getOrNull(i + 1)?.trim().orEmpty()
                    if (team.isEmpty() && !starts(next, "DECLINATION:") && !isHeading(next)) { team = next; i++ }
                }
                starts(l, "DECLINATION:") -> header = l
                isHeading(l) -> heading = l.uppercase()
                else -> { i++; continue }
            }
            i++
            rowsAt = i
            if (heading.isNotEmpty()) break
        }
        if (date in NO_DATE) date = null

        val declination = item(header, "DECLINATION")?.let { text ->
            number(text.substringBefore(' ')) ?: null.also { notes += "The declination couldn't be read, so none was set." }
        } ?: 0.0
        val layout = layout(item(header, "FORMAT")?.substringBefore(' '), heading)
        layout.assumed?.let { assumed += it }
        // Backsights have their own corrections; without any, the foresights' are theirs too.
        val corr = corrections(header, "CORRECTIONS", 3, notes).takeUnless { closed } ?: DoubleArray(3)
        val corr2 = corrections(header, "CORRECTIONS2", 2, notes).takeUnless { closed } ?: corr
        item(header, "DISCOVERY")?.takeIf { d -> parseDate(d).let { it == null || (it != date && it !in NO_DATE) } }
            ?.let { notes += "The date of discovery, $it, was left out." }
        // Compass joins a survey's prefix to its station names with a |. A name with a | in it already
        // has a prefix, and one that starts with a | goes without.
        val prefix = item(header, "PREFIX")?.substringBefore(' ')
        fun station(n: String) = if ('|' in n) n.removePrefix("|").ifEmpty { n } else if (prefix != null) "$prefix|$n" else n

        fun len(feet: Double) = if (layout.metres) feet * Lengths.METRES_PER_FOOT else feet
        val skipped = ArrayList<String>()
        val rows = lines.subList(rowsAt, lines.size).filter { it.isNotBlank() }.mapNotNull { line ->
            row(line, layout.backsights, ::station).also { if (it == null) skipped += line.trim().take(40) }
        }
        if (skipped.size == 1) notes += "A line that isn't a shot was skipped: ${skipped[0]}"
        if (skipped.size > 1) notes += "${skipped.size} lines that aren't shots were skipped, the first: ${skipped[0]}"
        if (prefix != null && rows.isNotEmpty()) assumed += "Station names start with the survey's prefix, as in Compass: ${rows[0].from}."
        if (!layout.backsights && layout.assumed == null && "AZM2" in heading) {
            val twoNumbers = rows.count { r -> r.comment.split(' ').let { it.size >= 2 && number(it[0]) != null && number(it[1]) != null } }
            if (twoNumbers > 0) assumed += "The headings name backsights but FORMAT says there are none, so the numbers in " +
                "their place on ${shots(twoNumbers)} went into the comments."
        }

        val shots = ArrayList<ImportedShot>()
        val sizes = PassageSizes(::len)
        var turned = 0
        var undrawn = 0
        var fixed = 0
        var filled = 0
        var backwards = 0
        val noBearing = ArrayList<String>()
        val level = ArrayList<String>()
        val toItself = ArrayList<String>()
        val unsaid = ArrayList<String>()
        // A splay's far end is a made-up station. One that other shots use as well is a real one, and
        // the shot to it stays a leg, so nothing comes apart.
        val legStations = rows.filter { 'S' !in it.flags }.flatMap { listOf(it.from, it.to) }.toSet()
        for (row in rows) {
            val excluded = 'X' in row.flags
            if (row.from == row.to) {
                // A zero-length shot from a station to itself only carries that station's passage sizes.
                sizes.add(row.from, row, excluded)
                if (row.length != 0.0) toItself += row.from
                else if (row.comment.isNotEmpty() && row.comment != "LRUD only") unsaid += "${row.from} (${row.comment})"
                continue
            }
            // P only keeps a shot off Compass's plot. It still places stations and closes loops.
            if ('P' in row.flags && !excluded) undrawn++
            if ('C' in row.flags && !excluded) fixed++
            val flags = buildSet {
                if (excluded) add(ShotFlag.EXCLUDED)
                if ('L' in row.flags) add(ShotFlag.DUPLICATE)
            }
            val pair = readings(row, corr, corr2)
            var length = row.length + corr[2]
            if (length < 0) { length = -length; pair.turnAll(); backwards++ }
            if (pair.turnBackIfStoredTurned()) turned++
            if (pair.bearing == null) {
                if (!pair.vertical && length > 0) { noBearing += "${row.from} to ${row.to}"; continue }
                pair.needsNoBearing()
            }
            if (pair.clino == null) { if (length > 0) level += "${row.from} to ${row.to}"; pair.isLevel() }
            if (pair.fillGaps()) filled++
            val fore = pair.fore
            val back = pair.back
            val c = row.comment.ifBlank { null }
            // A splay stays at the end that is a station, pointing away from it.
            val atFrom = row.to !in legStations
            val splayAt = if ('S' !in row.flags || (!atFrom && row.from in legStations)) null else if (atFrom) row.from else row.to
            if (splayAt != null) {
                val away = (if (atFrom) fore else back)
                    ?: (if (atFrom) back else fore)!!.let { SurveyImport.reversed(it.first, it.second) }
                shots += ImportedShot(splayAt, null, len(length), away.first, away.second, c, flags - ShotFlag.DUPLICATE)
            } else {
                fore?.let { shots += ImportedShot(row.from, row.to, len(length), it.first, it.second, c, flags) }
                back?.let { shots += ImportedShot(row.to, row.from, len(length), it.first, it.second, if (fore == null) c else null, flags) }
            }
            val at = if (layout.lrudAt == 'T') row.to else row.from
            if (splayAt == null || at == splayAt) sizes.add(at, row, excluded)
        }
        if (shots.isEmpty()) {
            empty += name.ifEmpty { cave.ifEmpty { "one with no name" } }
            return null
        }
        if (layout.lrudAt == null && sizes.any) assumed +=
            "Old Compass files don't say which end of a shot the passage sizes (LRUD) are for, so the From station was assumed."
        if (backwards > 0) notes += "${shots(backwards)} with a negative length ${were(backwards)} turned round, so the length is positive."
        if (noBearing.isNotEmpty()) notes += "${shots(noBearing.size)} with no bearing ${were(noBearing.size)} skipped: ${some(noBearing)}."
        if (level.isNotEmpty()) notes += "${shots(level.size)} with no inclination came in as level: ${some(level)}."
        if (toItself.isNotEmpty()) notes += "${shots(toItself.size)} from a station to itself ${were(toItself.size)} left out: ${some(toItself)}."
        if (unsaid.isNotEmpty()) notes += "Comments on lines with only passage sizes were left out: ${some(unsaid)}."
        if (filled > 0) notes += "${shots(filled)} lacked a reading at one end, which was worked out from the other end."
        if (turned > 0) notes += "$turned backsight${if (turned == 1) " was" else "s were"} stored already turned round and came in as read."
        if (undrawn > 0) notes += "${shots(undrawn)} that Compass leaves off its plot came in like the others."
        if (fixed > 0) notes += "${shots(fixed)} that Compass holds still when it closes loops can move here like the others."
        rows.flatMap { r -> r.flags.filter { it !in "LPXCS" }.toList() }.distinct().takeIf { it.isNotEmpty() }
            ?.let { notes += "Flags the app doesn't know were left out: ${it.joinToString(" ")}." }
        if (sizes.dropped > 0) notes += "Passage sizes were noted more than once at ${sizes.dropped} station${if (sizes.dropped == 1) "" else "s"}, and the first were kept."
        val withLrud = SurveyImport.withLrud(shots, sizes.byStation, notes)

        // The app's own Compass files put "Sketcher: …" in the comment and end it with "Sabacon
        // <version>" ("Cave Survey <version>" under its first name). Only the end is the app's
        // mark: a comment about Sabacon itself is the surveyor's own words.
        val said = comment.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        val signed = said.isNotEmpty() && AppName.signsCompass(said.last())
        val parts = if (signed) said.dropLast(1) else said
        // With no cave filled in, the app's files have the survey's whole name on the first line, which
        // Compass keeps for the cave; the SURVEY NAME line only has room for 12 letters of it.
        val wholeName = cave.takeIf { signed && CompassExport.surveyName(it) == name }
        val sketcher = parts.firstOrNull { it.startsWith("Sketcher: ") }?.removePrefix("Sketcher: ")?.trim() ?: ""
        val surveyComment = parts.filterNot { it.startsWith("Sketcher: ") }.joinToString(" - ")
        val info = SurveyInfo(
            // Compass names have no spaces; underscores usually stand for them.
            // Some programs write ??? for a survey with no name.
            name = wholeName ?: name.replace('_', ' ').trim().takeIf { n -> n.any { it.isLetterOrDigit() } } ?: fileName,
            date = date ?: LocalDate.now().also { notes += "The survey gives no date, so today's date was used." },
            team = team,
            lengthUnit = if (layout.metres) Lengths.METRES else Lengths.FEET,
            declination = declination.takeIf { it != 0.0 },
            comment = listOf(surveyComment, "Imported from $fileName.dat").filter { it.isNotBlank() }.joinToString(". "),
            cave = if (wholeName != null) "" else cave,
            sketcher = sketcher,
        )
        return ImportedSurvey(info, withLrud, (assumed + notes).distinct())
    }

    /** One line of the file: the nine columns every version has, the backsight if there is one, and the rest. */
    private class Row(
        val from: String, val to: String, val length: Double, val bearing: Double, val inc: Double,
        val left: Double, val up: Double, val down: Double, val right: Double,
        val backBearing: Double?, val backInc: Double?, val flags: String, val comment: String,
    )

    /** Reads [line], or gives null when it isn't a shot. [station] turns a name as written into the station's name. */
    private fun row(line: String, backsights: Boolean, station: (String) -> String = { it }): Row? {
        var at = 0
        fun word(): String {
            while (at < line.length && line[at] <= ' ') at++
            val start = at
            while (at < line.length && line[at] > ' ') at++
            return line.substring(start, at)
        }
        val from = word()
        val to = word()
        val n = List(7) { number(word()) ?: return null }
        val afterNine = at
        var backBearing = if (backsights) number(word()) else null
        var backInc = if (backBearing != null) number(word()) else null
        if (backInc == null) { backBearing = null; at = afterNine }
        // Flags are written #|...# and the comment is the rest of the line. With the closing # lost,
        // the flags are the letters up to the next space.
        var comment = line.substring(at)
        var flags = ""
        val mark = comment.indexOf("#|")
        if (mark >= 0) {
            val end = comment.indexOf('#', mark + 2)
            val closed = end >= 0 && SPACES !in comment.substring(mark + 2, end).trim()
            val stop = if (closed) end else comment.indexOfAny(charArrayOf(' ', '\t'), mark + 2).let { if (it < 0) comment.length else it }
            flags = comment.substring(mark + 2, stop).uppercase().trim()
            comment = comment.substring(0, mark) + " " + comment.substring(if (closed) stop + 1 else stop)
        }
        // A station whose name starts with ) is the made-up far end of a splay.
        if (from.startsWith(")") || to.startsWith(")")) flags += "S"
        return Row(station(from), station(to), n[0], n[1], n[2], n[3], n[4], n[5], n[6], backBearing, backInc, flags,
            comment.trim().replace(SPACES, " "))
    }

    /** A shot's readings from its two ends, corrected; null for one that wasn't taken. */
    private class Readings(var foreAz: Double?, var foreInc: Double?, var backAz: Double?, var backInc: Double?, val vertical: Boolean) {
        val bearing get() = foreAz ?: backAz
        val clino get() = foreInc ?: backInc
        val fore get() = foreAz?.let { az -> foreInc?.let { SurveyImport.normAz(az) to it } }
        val back get() = backAz?.let { az -> backInc?.let { SurveyImport.normAz(az) to it } }

        /** Points the whole shot the other way, for a length written as negative. */
        fun turnAll() {
            foreAz = foreAz?.plus(180.0); foreInc = foreInc?.unaryMinus()
            backAz = backAz?.plus(180.0); backInc = backInc?.unaryMinus()
        }

        /**
         * Backsights are kept as read, about opposite the foresight. A file that stored them already
         * turned round gives a back bearing near the fore bearing; true if this was one.
         */
        fun turnBackIfStoredTurned(): Boolean {
            val f = foreAz ?: return false
            val b = backAz ?: return false
            if (vertical || abs(((b - f) % 360.0 + 540.0) % 360.0 - 180.0) >= 90.0) return false
            backAz = b + 180.0; backInc = backInc?.unaryMinus()
            return true
        }

        /** No bearing was taken, and none is needed: the shot is vertical or has no length. */
        fun needsNoBearing() { if (foreInc != null || backInc == null) foreAz = 0.0 else backAz = 0.0 }

        fun isLevel() { if (foreAz != null) foreInc = 0.0 else backInc = 0.0 }

        /**
         * Takes a missing reading from the other end's, turned round, so the shot lies where Compass
         * puts it. When the two ends hold only one bearing and one inclination between them, they
         * become one foresight. True if that mattered.
         */
        fun fillGaps(): Boolean {
            if ((foreAz == null && foreInc == null) || (backAz == null && backInc == null)) return false
            if (fore != null && back != null) return false
            val both = (foreAz != null && backAz != null) || (foreInc != null && backInc != null)
            val az = foreAz ?: if (vertical) 0.0 else backAz!! + 180.0
            val inc = foreInc ?: -backInc!!
            foreAz = az; foreInc = inc
            if (both) { backAz = backAz ?: (az + 180.0); backInc = backInc ?: -inc } else { backAz = null; backInc = null }
            return !vertical
        }
    }

    private fun readings(row: Row, corr: DoubleArray, corr2: DoubleArray): Readings {
        fun taken(v: Double?) = v?.takeIf { abs(it) < NOT_TAKEN }
        fun upright(v: Double?) = v != null && abs(abs(v) - 90.0) < VERTICAL
        val az = taken(row.bearing)
        val inc = taken(row.inc)
        return Readings(
            foreAz = az?.plus(corr[0]),
            // A plumbed shot has no bearing, and its 90 isn't a clino reading to correct.
            foreInc = if (az == null && upright(inc)) inc else inc?.plus(corr[1]),
            backAz = taken(row.backBearing)?.plus(corr2[0]),
            backInc = taken(row.backInc)?.plus(corr2[1]),
            vertical = upright(inc ?: taken(row.backInc)),
        )
    }

    /** The passage sizes noted at each station. The first ones count, but not all zeros where there are real ones. */
    private class PassageSizes(private val len: (Double) -> Double) {
        private class Noted(val sizes: List<Double?>, val real: Boolean)

        private val noted = LinkedHashMap<String, Noted>()
        private val again = HashSet<String>()

        /** Left, right, up and down by station; null for one that wasn't measured. */
        val byStation get() = noted.mapValues { it.value.sizes }
        val any get() = noted.values.any { it.real }
        /** How many stations had other sizes as well, which were left out. */
        val dropped get() = again.size

        fun add(station: String, row: Row, excluded: Boolean) {
            val sizes = listOf(row.left, row.right, row.up, row.down).map { v -> v.takeIf { it >= 0.0 }?.let(len) }
            if (sizes.all { it == null }) return
            val real = !excluded && sizes.any { it != null && it > 0.0 }
            val had = noted[station]
            if (had == null || (real && !had.real)) noted[station] = Noted(sizes, real)
            else if (real && sizes != had.sizes) again += station
        }
    }

    private fun starts(line: String, label: String) = line.trimStart().startsWith(label, ignoreCase = true)

    private fun isHeading(line: String) =
        starts(line, "FROM") && line.contains(" TO", ignoreCase = true) && row(line, false) == null

    private val SPACES = Regex("\\s+")
    private val NUMBER = Regex("[-+]?(\\d+([.,]\\d*)?|[.,]\\d+)([eE][-+]?\\d+)?")

    /** The items that can follow DECLINATION: on its line. Which of them a file has depends on its version. */
    private val ITEM = Regex("(?<![A-Z0-9])(DECLINATION|FORMAT|CORRECTIONS2?|DISCOVERY|PREFIX):", RegexOption.IGNORE_CASE)

    /** What follows [label] in the header line, up to the next item; null if it isn't there or is empty. */
    private fun item(header: String, label: String): String? {
        val all = ITEM.findAll(header).toList()
        val k = all.indexOfFirst { it.groupValues[1].equals(label, ignoreCase = true) }
        if (k < 0) return null
        val end = if (k + 1 < all.size) all[k + 1].range.first else header.length
        return header.substring(all[k].range.last + 1, end).trim().replace(SPACES, " ").ifEmpty { null }
    }

    private fun corrections(header: String, label: String, count: Int, notes: MutableList<String>): DoubleArray? {
        val words = item(header, label)?.split(' ') ?: return null
        val n = words.take(count).map(::number).takeWhile { it != null }
        if (n.size < count) notes += "$label holds ${n.size} of its $count numbers, so the rest were taken as 0."
        return DoubleArray(count) { n.getOrNull(it) ?: 0.0 }
    }

    /** A number as Compass writes it. Old versions could write a decimal comma, as Windows does in some countries. */
    private fun number(word: String): Double? = if (NUMBER.matches(word)) word.replace(',', '.').toDoubleOrNull() else null

    private fun shots(n: Int) = "$n shot${if (n == 1) "" else "s"}"
    private fun were(n: Int) = if (n == 1) "was" else "were"
    private fun some(list: List<String>) = list.take(3).joinToString(", ") + if (list.size > 3) " and ${list.size - 3} more" else ""

    /**
     * "12 21 2026", month first. Old files have two-digit years. No survey is from the future, so
     * 26 is 2026 and 85 is 1985. A tablet's clock can be years behind, so this year counts at least
     * as the year this was written.
     */
    internal fun parseDate(s: String, today: LocalDate = LocalDate.now()): LocalDate? {
        val p = s.trim().split(Regex("[\\s/.-]+")).mapNotNull { it.toIntOrNull() }
        if (p.size < 3) return null
        val y = when {
            p[2] >= 1000 -> p[2]
            p[2] >= 100 -> return null
            2000 + p[2] <= maxOf(today.year, 2026) -> 2000 + p[2]
            else -> 1900 + p[2]
        }
        return try { LocalDate.of(y, p[0], p[1]) } catch (_: Exception) { null }
    }
}
