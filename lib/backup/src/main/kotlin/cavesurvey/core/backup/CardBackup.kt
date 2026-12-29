package cavesurvey.core.backup

import cavesurvey.core.durable.Durable
import cavesurvey.core.LineCodec
import cavesurvey.core.LogEntry
import cavesurvey.core.store.ShotLog
import cavesurvey.core.store.SurveyFolder
import cavesurvey.core.SurveyInfo
import cavesurvey.core.store.SurveyInfoFile
import cavesurvey.core.store.SurveyLibrary
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

/**
 * Keeps a copy of each survey folder on the SD card, and brings one back.
 *
 * On the card each survey is a folder of the same plain files as on the tablet (survey.txt,
 * shots.log, survey.svx, sketches/), so a computer can read them straight off the card, plus
 * `card-backup.txt`, which says what was copied. The tablet's `backups/` folder is not copied.
 *
 * The rules:
 * - It only ever reads the survey folders on the tablet. Restoring writes a new folder and
 *   never replaces one that is there.
 * - A file on the card is replaced by writing `name.new` in full, then deleting `name`, then
 *   renaming. At every moment the card holds one whole copy: `name`, or `name.new` alone.
 * - Nothing on the card is deleted apart from its own old copies, so a backup of an earlier
 *   trip stays there even when the tablet no longer has that survey.
 * - A card folder is only written for the survey it was made for. shots.log is only ever added
 *   to, so a survey is the same one when its shots.log still starts with what was copied. A
 *   different survey with the same name gets a folder of its own (`Name-2`).
 * - While shooting, a long shots.log is not written again for every shot: the lines added since
 *   its last whole copy go into a small file beside it, `shots.log.more`, which is replaced the
 *   same safe way. No file on the card is ever added to in place, so a card pulled out mid-write
 *   can't harm what was on it. The two are put together when the survey is closed or restored.
 *
 * Not thread safe: the app runs it on one thread of its own.
 */
class CardBackup(private val card: CardFolder, private val clock: Clock = Clock.systemUTC()) {
    companion object {
        const val MANIFEST = "card-backup.txt"
        const val NEW = ".new"
        /** Room kept free on the card beyond each file written. */
        const val SPARE_BYTES = 1L shl 20
        /** The lines of shots.log added since its last whole copy on the card. */
        const val MORE = SurveyFolder.LOG + ".more"
        /** A file up to this size is always copied whole: a card writes in blocks about as big anyway. */
        const val WHOLE_BYTES = 32 * 1024
        /** While shooting, a survey.svx bigger than [WHOLE_BYTES] is copied this often at most. */
        const val SVX_EVERY_MS = 5 * 60 * 1000L
        /**
         * How much may wait in [MORE] beside a whole copy of [size] bytes before that is written again:
         * more beside a longer log, so that neither of the two costs much more than the other.
         */
        internal fun mostWaiting(size: Long): Long = (size / 8).coerceIn(16L * 1024, 64L * 1024)
        private val MORE_HEADER = Regex("^# shots\\.log from byte (\\d+) crc=([0-9a-f]{8})$")
        private const val STAGING = ".restoring"
    }

    sealed class Result {
        /** The card copy is up to date. [files] were written this time ([bytes] in all). */
        data class Done(val folder: File, val dir: String, val files: Int, val bytes: Long) : Result()
        /** [local] when it was a file on the tablet that couldn't be read, and not the card's doing. */
        data class Failed(val folder: File?, val problem: CardProblem, val local: Boolean = false) : Result()
    }

    /** A survey found on the card. [onTablet] is the tablet folder holding the same survey, if any. */
    data class CardSurvey(
        val dir: String,
        val name: String,
        val date: LocalDate?,
        val readings: Int,
        val copied: Instant?,
        val bytes: Long,
        val onTablet: File?,
    )

    /** Tablet folder path to the card folder its copies go to, for this connection. */
    private val claims = HashMap<String, String>()
    /** Card folder to what its card-backup.txt says (null when it has none), read once per connection. */
    private var manifests: MutableMap<String, Manifest?>? = null
    private val madeDirs = HashSet<String>()
    /** Card folders looked over since connecting, or since a copy there failed. */
    private val lookedOver = HashSet<String>()
    /** Card folders whose shots.log was written, or read back and found right, since connecting. */
    private val logTrusted = HashSet<String>()
    /** When each card folder's survey.svx was last copied. */
    private val svxCopied = HashMap<String, Instant>()

    /** Starts again from what is on the card, as after the card was taken out or changed. */
    fun forget() {
        claims.clear()
        manifests = null
        madeDirs.clear()
        lookedOver.clear()
        logTrusted.clear()
        svxCopied.clear()
    }

    /** The tablet no longer has the survey in [folder]: another one made there later is not the same. */
    fun released(folder: File) { claims.remove(folder.path) }

    /**
     * Brings the card copy of one survey up to date. Copies only the files that changed.
     *
     * With [whole] (closing a survey, leaving the app, starting up) the card ends up with the same
     * files as the tablet. Without it, as while shooting, the newest shots reach the card just the
     * same, but the long files they are added to aren't all written again each time.
     */
    fun backup(folder: File, whole: Boolean = true): Result {
        return try {
            card.problem()?.let { return Result.Failed(folder, it) }
            copy(folder, whole)
        } catch (e: UnreadableHere) {
            Result.Failed(folder, CardProblem(CardTrouble.FAILED, e.message!!), local = true)
        } catch (e: Exception) {
            // What the card holds now is uncertain, so the next copy looks it over first.
            claims[folder.path]?.let { lookedOver -= it; logTrusted -= it }
            // Check the card again: a card taken out mid-copy fails in all sorts of ways.
            val problem = runCatching { card.problem() }.getOrNull() ?: CardProblem.from(e)
            if (problem.trouble == CardTrouble.MISSING) forget()
            Result.Failed(folder, problem)
        }
    }

    /** A file of the survey on the tablet couldn't be read. */
    private class UnreadableHere(message: String) : IOException(message)

    /** Backs up every readable survey under [root]. Stops at the first card problem. */
    fun backupAll(root: File): List<Result> {
        val out = ArrayList<Result>()
        for (e in SurveyLibrary(root).list()) {
            if (e.problem != null) continue
            val r = backup(e.folder)
            out += r
            if (r is Result.Failed && !r.local) break
        }
        return out
    }

    /** A file as it is on the tablet at one moment. */
    private class Local(val bytes: ByteArray, val mtime: Long) { val crc = LineCodec.crcHex(bytes) }

    /** Reads a file of the survey; null when it went away since the folder was listed. */
    private fun local(rel: String, f: File): Local? {
        val mtime = f.lastModified()
        return try { Local(f.readBytes(), mtime) } catch (e: IOException) {
            if (!f.exists()) null else throw UnreadableHere("$rel on the tablet can't be read: ${e.message}")
        }
    }

    private fun copy(folder: File, whole: Boolean): Result.Done {
        val dir = dirFor(folder)
        val known = manifests()
        val old = known[dir]
        val entries = LinkedHashMap(old?.files ?: emptyMap())
        val date = runCatching { SurveyInfoFile(folder).read().info?.date }.getOrNull()
        var manifestDirty = old == null || old.source != folder.name || (date != null && old.date != date)
        if (dir !in lookedOver) {
            if (lookOver(dir, entries)) manifestDirty = true
            lookedOver += dir
        }
        var files = 0
        var bytes = 0L
        fun saveManifest() {
            val m = Manifest(folder.name, date, clock.instant(), LinkedHashMap(entries))
            writeSafely("$dir/$MANIFEST", m.text().toByteArray(Charsets.UTF_8))
            known[dir] = m
            manifestDirty = false
        }
        fun write(rel: String, data: ByteArray, entry: Manifest.Entry) {
            writeSafely("$dir/$rel", data)
            entries[rel] = entry
            files++
            bytes += data.size
            manifestDirty = true
        }
        /** Notes a new time stamp on a file whose content is on the card already. */
        fun touched(rel: String, prev: Manifest.Entry, now: Local) {
            if (prev.mtime == now.mtime) return
            entries[rel] = prev.copy(mtime = now.mtime)
            manifestDirty = true
        }

        /** shots.log, whole or as what was added since the last whole copy. */
        fun copyLog(f: File) {
            val base = entries[SurveyFolder.LOG]
            val more = entries[MORE]
            if (logHeld(entries, f) && !(whole && more != null)) return
            val now = local(SurveyFolder.LOG, f) ?: return
            val size = now.bytes.size.toLong()
            if (base != null && more == null && base.size == size && base.crc == now.crc) return touched(SurveyFolder.LOG, base, now)
            val follows = base != null && size > base.size && LineCodec.crcHex(now.bytes, base.size.toInt()) == base.crc
            val room = card.freeBytes().let { it == null || it >= size + SPARE_BYTES }
            val added = if (follows) size - base!!.size else 0
            if (follows && size > WHOLE_BYTES && (!room || !whole && added <= mostWaiting(base!!.size)) && logOnCard(dir, now.bytes, base!!.size.toInt())) {
                val text = moreHeader(base) + now.bytes.copyOfRange(base.size.toInt(), now.bytes.size)
                val entry = Manifest.Entry(text.size.toLong(), now.mtime, LineCodec.crcHex(text))
                if (more != null && more.size == entry.size && more.crc == entry.crc) touched(MORE, more, now) else write(MORE, text, entry)
                return
            }
            write(SurveyFolder.LOG, now.bytes, Manifest.Entry(size, now.mtime, now.crc))
            logTrusted += dir
            // The whole copy has these lines now. Until this is gone they are on the card twice, which does no harm.
            if (entries.remove(MORE) != null || size > WHOLE_BYTES) card.delete("$dir/$MORE")
        }

        fun copyOne(rel: String, f: File, readAhead: HashMap<String, Local?>, byName: Map<String, File>) {
            if (rel == SurveyFolder.LOG) {
                copyLog(f)
                // A new card folder says whose it is as soon as shots.log is on the card.
                if (old == null && files > 0) saveManifest()
                return
            }
            val prev = entries[rel]
            if (rel !in readAhead && prev != null && prev.size == f.length() && prev.mtime == f.lastModified()) return
            if (rel == SurveyFolder.SVX && !whole && prev != null && f.length() > WHOLE_BYTES) {
                val last = svxCopied[dir]
                if (last != null && clock.instant().toEpochMilli() - last.toEpochMilli() in 0 until SVX_EVERY_MS) return
            }
            if (rel.endsWith(".svg")) {
                val log = rel.removeSuffix(".svg") + ".log"
                byName[log]?.let { readAhead[log] = local(log, it) }
            }
            val now = (if (rel in readAhead) readAhead[rel] else local(rel, f)) ?: return
            if (rel == SurveyFolder.SVX) svxCopied[dir] = clock.instant()
            if (prev != null && prev.size == now.bytes.size.toLong() && prev.crc == now.crc) touched(rel, prev, now)
            else write(rel, now.bytes, Manifest.Entry(now.bytes.size.toLong(), now.mtime, now.crc))
        }

        // A sketch's log only makes sense with the SVG it follows on from: the log is read first, so
        // the SVG read after it is never the older of the two, and the SVG is written first, so a
        // copy that stops between them leaves the log that goes with the old SVG.
        val readAhead = HashMap<String, Local?>()
        val all = localFiles(folder)
        val byName = all.toMap()
        var unreadable: UnreadableHere? = null
        try {
            for ((rel, f) in all) {
                // One file the tablet can't read doesn't keep the others from the card.
                try { copyOne(rel, f, readAhead, byName) } catch (e: UnreadableHere) { if (unreadable == null) unreadable = e }
            }
        } catch (e: Exception) {
            // Note what did get there, so it isn't all written again on the next try.
            if (files > 0 && SurveyFolder.LOG in entries) runCatching { saveManifest() }
            throw e
        }
        if (manifestDirty && SurveyFolder.LOG in entries) saveManifest()
        unreadable?.let { throw it }
        return Result.Done(folder, dir, files, bytes)
    }

    /**
     * Looks over a card folder the first time it is used after connecting: finishes any swap that was
     * cut short, and strikes from [entries] every file that isn't there as it was written (deleted on
     * a computer, or cut off by a card pulled out), so that it is copied again. True when it struck any.
     */
    private fun lookOver(dir: String, entries: MutableMap<String, Manifest.Entry>): Boolean {
        val there = HashMap<String, Long>()
        fun walk(rel: String) {
            val path = if (rel.isEmpty()) dir else "$dir/$rel"
            val names = card.files(path)
            val plain = names.map { it.name }.toSet()
            for (f in names) {
                val name = f.name.removeSuffix(NEW)
                if (f.name.endsWith(NEW)) { if (name in plain) continue else card.rename("$path/${f.name}", name) }
                there[if (rel.isEmpty()) name else "$rel/$name"] = f.size
            }
            for (sub in card.dirs(path)) walk(if (rel.isEmpty()) sub else "$rel/$sub")
        }
        walk("")
        var struck = entries.entries.removeAll { (rel, e) -> there[rel] != e.size }
        // Lines that follow on from a whole copy that is gone are of no use without it.
        if (SurveyFolder.LOG !in entries && entries.remove(MORE) != null) struck = true
        return struck
    }

    /** Whether the card's shots.log really is the first [size] bytes of the tablet's; read back once per connection. */
    private fun logOnCard(dir: String, log: ByteArray, size: Int): Boolean {
        if (dir in logTrusted) return true
        val there = card.read("$dir/${SurveyFolder.LOG}")
        if (there.size != size || !there.contentEquals(log.copyOf(size))) return false
        logTrusted += dir
        return true
    }

    /** The first line of [MORE]: a note in the log's own way, so the two files joined by hand still read. */
    private fun moreHeader(base: Manifest.Entry): ByteArray =
        "# shots.log from byte ${base.size} crc=${base.crc}\n".toByteArray(Charsets.UTF_8)

    /**
     * shots.log as the card holds it: the whole copy with the lines in [MORE] put on its end; null
     * when the card has neither. Nothing either file holds is left out, even where they don't fit
     * together: the same line twice counts once when the log is read.
     */
    private fun readLog(dir: String): ByteArray? {
        val base = readResolved("$dir/${SurveyFolder.LOG}")
        val more = readResolved("$dir/$MORE") ?: return base
        val at = more.indexOf('\n'.code.toByte())
        val head = if (at < 0) null else MORE_HEADER.matchEntire(String(more, 0, at, Charsets.UTF_8))
        val lines = if (head == null) more else more.copyOfRange(at + 1, more.size)
        if (base == null) return (ShotLog.HEADER + "\n").toByteArray(Charsets.UTF_8) + lines
        val from = head?.groupValues?.get(1)?.toIntOrNull()
        if (from != null && from <= base.size && LineCodec.crcHex(base, from) == head.groupValues[2]) {
            // A whole copy made since holds these lines already.
            return if (base.size >= from + lines.size) base else base.copyOf(from) + lines
        }
        val gap = if (base.isEmpty() || base.last() == '\n'.code.toByte()) ByteArray(0) else byteArrayOf('\n'.code.toByte())
        return base + gap + lines
    }

    /** The card folder for a survey: the one it was copied to before, or a new free name. */
    private fun dirFor(folder: File): String {
        val known = manifests()
        claims[folder.path]?.let { d ->
            // The survey may have been deleted and another of the same name made in its place, whose
            // shots must never go over the old one's. With no shots copied yet there is nothing to lose.
            val m = known[d]
            if (m == null || m.trivial || logHeld(m.files, File(folder, SurveyFolder.LOG)) || sameSurvey(m, folder, null)) return d
            claims.remove(folder.path)
        }
        val claimed = claims.values.toSet()
        val base = folder.name
        val date = runCatching { SurveyInfoFile(folder).read().info?.date }.getOrNull()
        fun fits(d: String, m: Manifest?) = m != null && d !in claimed && sameSurvey(m, folder, date)
        val dir = known.entries.firstOrNull { (d, m) -> m?.source == base && fits(d, m) }?.key
            ?: known.entries.firstOrNull { (d, m) -> m != null && !m.trivial && fits(d, m) }?.key
            ?: freeName(base, known.keys + claimed)
        claims[folder.path] = dir
        return dir
    }

    /** Whether shots.log on the tablet ([f]) still has the size and time stamp it had when it was last copied. */
    private fun logHeld(files: Map<String, Manifest.Entry>, f: File): Boolean {
        val base = files[SurveyFolder.LOG] ?: return false
        val more = files[MORE]
        val size = base.size + if (more != null) more.size - moreHeader(base).size else 0
        return size == f.length() && (more ?: base).mtime == f.lastModified()
    }

    private fun freeName(base: String, taken: Set<String>): String {
        val lower = taken.map { it.lowercase() }.toSet()
        if (base.lowercase() !in lower) return base
        var n = 2
        while ("$base-$n".lowercase() in lower) n++
        return "$base-$n"
    }

    /**
     * Whether a card folder holds an earlier copy of this survey: the tablet's shots.log still
     * starts with exactly what was copied. A copy taken before any shot only has the header,
     * which every survey shares, so then the survey's date must match too.
     */
    private fun sameSurvey(m: Manifest, folder: File, date: LocalDate?): Boolean {
        val e = m.files[SurveyFolder.LOG] ?: return false
        val log = File(folder, SurveyFolder.LOG)
        if (!log.isFile || log.length() < e.size) return false
        val prefix = ByteArray(e.size.toInt())
        RandomAccessFile(log, "r").use { it.readFully(prefix) }
        if (LineCodec.crcHex(prefix) != e.crc) return false
        return !m.trivial || (m.date != null && m.date == date)
    }

    /** Every survey folder on the card and its card-backup.txt, read once per connection. */
    private fun manifests(): MutableMap<String, Manifest?> {
        manifests?.let { return it }
        val map = LinkedHashMap<String, Manifest?>()
        for (d in card.dirs("")) {
            if (d.startsWith(".")) continue
            fun noted() = readResolved("$d/$MANIFEST")?.let { Manifest.parse(it) }
            map[d] = try {
                // Tried twice, since one slip here would start a second folder for the survey.
                (try { noted() } catch (_: IOException) { noted() }) ?: withoutManifest(d)
            } catch (e: IOException) {
                // One folder that can't be read is left alone; a card that has gone is not taken for an empty one.
                if (card.problem() != null) throw e else null
            }
        }
        manifests = map
        return map
    }

    /**
     * What a card folder holds when its card-backup.txt is missing or damaged, worked out from its
     * shots.log, so the survey it belongs to finds it again instead of starting a second folder.
     */
    private fun withoutManifest(d: String): Manifest? {
        val log = readResolved("$d/${SurveyFolder.LOG}") ?: return null
        val date = runCatching { readResolved("$d/${SurveyInfoFile.NAME}")?.let { SurveyInfo.parse(it) }?.date }.getOrNull()
        return Manifest(d, date, null, mapOf(SurveyFolder.LOG to Manifest.Entry(log.size.toLong(), 0, LineCodec.crcHex(log))))
    }

    /** Replaces a card file so that one whole copy is there at every moment. */
    private fun writeSafely(path: String, bytes: ByteArray) {
        val name = path.substringAfterLast('/')
        val parent = path.substringBeforeLast('/', "")
        if (parent.isNotEmpty() && madeDirs.add(parent)) card.mkdirs(parent)
        val tmp = path + NEW
        if (card.exists(tmp)) {
            // Left from an earlier try. If it is the only copy, the swap was cut short after
            // the delete: finish it first, so the only copy is never thrown away.
            if (card.exists(path)) card.delete(tmp) else card.rename(tmp, name)
        }
        val free = card.freeBytes()
        if (free != null && free < bytes.size + SPARE_BYTES) {
            throw CardException(CardProblem(CardTrouble.FULL, "only $free bytes free, ${bytes.size} needed"))
        }
        try {
            card.create(tmp, bytes)
        } catch (e: Exception) {
            runCatching { card.delete(tmp) }
            throw e
        }
        card.delete(path)
        card.rename(tmp, name)
    }

    /** A card file, or its `.new` copy when a swap was cut short; null when neither is there. */
    private fun readResolved(path: String): ByteArray? = when {
        card.exists(path) -> card.read(path)
        card.exists(path + NEW) -> card.read(path + NEW)
        else -> null
    }

    /** The surveys on the card, newest copy first, each matched with the tablet folder holding it. */
    fun list(tabletFolders: List<File> = emptyList()): List<CardSurvey> {
        card.problem()?.let { throw CardException(it) }
        val out = ArrayList<CardSurvey>()
        for (d in card.dirs("")) {
            if (d.startsWith(".")) continue
            val names = resolvedFiles(d)
            if (SurveyFolder.LOG !in names && SurveyInfoFile.NAME !in names && MORE !in names) continue
            val info = runCatching { readResolved("$d/${SurveyInfoFile.NAME}")?.let { SurveyInfo.parse(it) } }.getOrNull()
            val m = runCatching { readResolved("$d/$MANIFEST")?.let { Manifest.parse(it) } }.getOrNull()
            val readings = runCatching { readLog(d)?.let { countReadings(it) } }.getOrNull() ?: 0
            val onTablet = m?.let { man ->
                tabletFolders.firstOrNull { f ->
                    runCatching {
                        val date = SurveyInfoFile(f).read().info?.date
                        (man.source == f.name || !man.trivial) && sameSurvey(man, f, date)
                    }.getOrDefault(false)
                }
            }
            out += CardSurvey(d, info?.name ?: d, info?.date, readings, m?.copied,
                names.values.sum(), onTablet)
        }
        return out.sortedByDescending { it.copied ?: Instant.EPOCH }
    }

    /** File names in a card folder (and its subfolders) with sizes, `.new` copies resolved. */
    private fun resolvedFiles(dir: String): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        fun walk(rel: String) {
            val path = if (rel.isEmpty()) dir else "$dir/$rel"
            val files = card.files(path)
            val plain = files.filter { !it.name.endsWith(NEW) }.map { it.name }.toSet()
            for (f in files) {
                val name = if (f.name.endsWith(NEW)) f.name.removeSuffix(NEW) else f.name
                if (f.name.endsWith(NEW) && name in plain) continue
                if (rel.isEmpty() && name == MANIFEST) continue
                out[if (rel.isEmpty()) name else "$rel/$name"] = f.size
            }
            for (sub in card.dirs(path)) walk(if (rel.isEmpty()) sub else "$rel/$sub")
        }
        walk("")
        return out
    }

    private fun countReadings(bytes: ByteArray): Int =
        String(bytes, Charsets.UTF_8).lineSequence().count { line ->
            if (line.isEmpty() || line.startsWith("#")) return@count false
            val body = LineCodec.unseal(line.trimEnd('\r').toByteArray(Charsets.UTF_8)) ?: return@count false
            runCatching { LogEntry.parse(body) is LogEntry.Reading }.getOrDefault(false)
        }

    /**
     * Copies a survey from the card into a new folder under [root] and returns it. The copy is
     * built in a hidden folder first and moved into place in one step, so a cut-short restore
     * never leaves half a survey in the list. An existing folder is never replaced: if the
     * name is taken the copy gets `-2` and so on.
     */
    fun restore(dir: String, root: File): File {
        card.problem()?.let { throw CardException(it) }
        // With shots.log deleted from the card, the newest shots are still in the file beside it.
        val files = resolvedFiles(dir).keys.let { if (MORE in it) it - MORE + SurveyFolder.LOG else it }
        if (SurveyFolder.LOG !in files && SurveyInfoFile.NAME !in files) throw IOException("$dir on the card holds no survey")
        root.mkdirs()
        val staging = File(root, STAGING)
        staging.listFiles()?.forEach { it.deleteRecursively() }   // only ever half-made copies
        val work = File(staging, "$dir-${System.nanoTime().toString(36)}")
        work.mkdirs()
        for (rel in files) {
            val bytes = (if (rel == SurveyFolder.LOG) readLog(dir) else readResolved("$dir/$rel")) ?: throw IOException("$rel vanished from the card")
            val target = File(work, rel)
            Durable.replace(target, bytes)
            if (!target.readBytes().contentEquals(bytes)) throw IOException("$rel did not copy correctly")
        }
        File(work, SurveyFolder.BACKUPS).mkdirs()
        var dest = File(root, dir)
        var n = 2
        while (dest.exists()) dest = File(root, "$dir-${n++}")
        Files.move(work.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
        Durable.syncDir(root)
        staging.delete()
        return dest
    }

    /** The files of a survey folder that go to the card, most precious first. */
    internal fun localFiles(folder: File): List<Pair<String, File>> =
        folder.walkTopDown()
            .onEnter { it == folder || (it.name != SurveyFolder.BACKUPS && !it.name.startsWith(".")) }
            .filter { it.isFile && Durable.TMP_MARK !in it.name && !it.name.startsWith(".") }
            .map { it.relativeTo(folder).invariantSeparatorsPath to it }
            .sortedWith(compareBy({ rank(it.first) }, { it.first.substringBeforeLast('.') }, { !it.first.endsWith(".svg") }, { it.first }))
            .toList()

    private fun rank(rel: String) = when {
        rel == SurveyFolder.LOG -> 0
        rel == SurveyInfoFile.NAME -> 1
        rel.endsWith(".log") || rel.endsWith(".svg") -> 2
        else -> 3
    }
}

/** What `card-backup.txt` in a card folder says: whose copy it is and what was copied. */
internal data class Manifest(
    /** The survey's folder name on the tablet it was copied from. */
    val source: String,
    /** The survey's date from its survey.txt. */
    val date: LocalDate?,
    val copied: Instant?,
    val files: Map<String, Entry>,
) {
    data class Entry(val size: Long, val mtime: Long, val crc: String)

    /** True when the copied shots.log held no more than its header line. */
    val trivial: Boolean get() = (files[SurveyFolder.LOG]?.size ?: 0) <= ShotLog.HEADER.length + 2

    fun text(): String {
        val sb = StringBuilder()
        sb.append(HEADER).append('\n')
        sb.append("source=").append(LineCodec.encodeValue(source)).append('\n')
        sb.append("date=").append(date?.toString() ?: "").append('\n')
        sb.append("copied=").append(copied?.toString() ?: "").append('\n')
        for ((path, e) in files) {
            sb.append("file=").append(LineCodec.encodeValue(path))
                .append(" size=").append(e.size).append(" mtime=").append(e.mtime).append(" crc=").append(e.crc).append('\n')
        }
        val body = sb.toString()
        return body + "check=" + LineCodec.crcHex(body.toByteArray(Charsets.UTF_8)) + "\n"
    }

    companion object {
        const val HEADER = "# cave-survey card backup v1"

        /** Reads card-backup.txt, or null if it is damaged. */
        fun parse(bytes: ByteArray): Manifest? {
            val text = String(bytes, Charsets.UTF_8)
            val at = text.lastIndexOf("check=")
            if (at < 0) return null
            val body = text.substring(0, at)
            if (LineCodec.crcHex(body.toByteArray(Charsets.UTF_8)) != text.substring(at + 6).trim()) return null
            return try {
                var source: String? = null
                var date: LocalDate? = null
                var copied: Instant? = null
                val files = LinkedHashMap<String, Entry>()
                for (line in body.lines()) {
                    if (line.isBlank() || line.startsWith("#")) continue
                    when {
                        line.startsWith("source=") -> source = LineCodec.decodeValue(line.substring(7))
                        line.startsWith("date=") -> date = line.substring(5).takeIf { it.isNotEmpty() }?.let { LocalDate.parse(it) }
                        line.startsWith("copied=") -> copied = line.substring(7).takeIf { it.isNotEmpty() }?.let { Instant.parse(it) }
                        line.startsWith("file=") -> {
                            val parts = line.split(' ')
                            val kv = parts.drop(1).associate { it.substringBefore('=') to it.substringAfter('=') }
                            files[LineCodec.decodeValue(parts[0].substring(5))] =
                                Entry(kv.getValue("size").toLong(), kv.getValue("mtime").toLong(), kv.getValue("crc"))
                        }
                    }
                }
                Manifest(source ?: return null, date, copied, files)
            } catch (_: Exception) {
                null
            }
        }
    }
}
