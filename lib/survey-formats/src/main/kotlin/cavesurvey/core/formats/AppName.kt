package cavesurvey.core.formats

/**
 * The app's name as people read it, and as the files it makes carry it.
 *
 * Folder names, file headers ("# cave-survey …") and package names keep the first name, Cave
 * Survey: they are how surveys already saved are found and read, and nobody meets them as the
 * app's name.
 */
object AppName {
    const val NAME = "Sabacon"

    /** Every name the app has had, newest first. Files made under any of them are its own. */
    val ALL = listOf(NAME, "Cave Survey")

    private val compassMark = Regex("(" + ALL.joinToString("|") { Regex.escape(it) } + ") \\S+")

    /** Whether this is the line the app signs its Survex files with, under any of its names. */
    fun signsSvx(line: String) = ALL.any { line.startsWith("; Written by $it ") }

    /** Whether this is "Sabacon <version>", the last part of a Compass comment the app wrote. */
    fun signsCompass(part: String) = compassMark.matches(part)
}
