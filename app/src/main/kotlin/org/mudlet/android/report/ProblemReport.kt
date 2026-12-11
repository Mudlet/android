package org.mudlet.android.report

import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Takes the player's secrets out of a report's text: each of [passwords] becomes [PASSWORD] and each of [logins]
 * [LOGIN], ignoring case, as written and in the escaped forms a log line may carry them in (JSON's or C's backslashes,
 * a URL's percent-encoding). Each of the profiles' [names] becomes [PROFILE] and each of their game [hosts] [HOST] in
 * the same forms, but only where no letter touches it, so that a profile named "a" leaves the words holding an "a" be.
 */
class Redactor(passwords: Collection<String>, logins: Collection<String>, names: Collection<String>, hosts: Collection<String>) {
    // Longest first, so a secret that holds a shorter one goes whole
    private val forms: List<Pair<String, String>> =
        listOf(passwords to PASSWORD, logins to LOGIN, names to PROFILE, hosts to HOST)
            .flatMap { (secrets, label) -> secrets.flatMap(::forms).map { it to label } }
            .distinctBy { it.first.lowercase() }
            .sortedByDescending { it.first.length }

    private val labels = forms.associate { (form, label) -> form.lowercase() to label }

    // One pass, so that a label put in is never searched again: a profile named "game" would turn "[game address]"
    // into "[[profile] address]"
    private val all = Regex(
        forms.joinToString("|") { (form, label) ->
            if (label == PROFILE || label == HOST) "(?<!\\p{L})${Regex.escape(form)}(?!\\p{L})" else Regex.escape(form)
        },
        RegexOption.IGNORE_CASE,
    )

    // A match whose lowercase is not its form's, as some letters' case folds, still goes
    fun redact(text: String): String = if (forms.isEmpty()) text else all.replace(text) { labels[it.value.lowercase()] ?: PASSWORD }

    private fun forms(secret: String): Set<String> {
        if (secret.isEmpty()) return emptySet()
        val escaped = secret.replace("\\", "\\\\").replace("\"", "\\\"")
        val encoded = URLEncoder.encode(secret, "UTF-8")
        return setOf(secret, escaped, encoded, encoded.replace("+", "%20"))
    }

    companion object {
        const val PASSWORD = "[password]"
        const val LOGIN = "[login]"
        const val PROFILE = "[profile]"
        const val HOST = "[game address]"
    }
}

/** The profiles' names, game hosts and logins, as the engine keeps them in its profiles' folders. */
class StoredProfiles(val names: List<String>, val hosts: List<String>, val logins: List<String>) {
    companion object {
        /**
         * Read from [profilesDir], the engine's `profiles` folder; null if it, or a profile's host or login, is
         * unreadable
         */
        fun read(profilesDir: File): StoredProfiles? {
            if (!profilesDir.exists()) return StoredProfiles(emptyList(), emptyList(), emptyList())
            val folders = profilesDir.listFiles()?.filter { it.isDirectory } ?: return null
            return StoredProfiles(
                folders.map { it.name },
                folders.map { item(it, "url") ?: return null },
                folders.map { item(it, "login") ?: return null },
            )
        }

        private fun item(folder: File, name: String): String? {
            val file = File(folder, name)
            if (!file.exists()) return ""
            return try {
                readQString(file.readBytes())
            } catch (_: IOException) {
                null
            }
        }
    }
}

/**
 * The text of a report: [header] (the versions, the device, the recent exits) and then as many of [log]'s newest
 * lines as fit in [maxChars], every line through [redactor] first. A null [log] is left out, as when a secret could
 * not be read and so could not be taken out of it. A report is sent as an Intent's text and put on the clipboard, both
 * through Binder, whose transaction is at most 1 MB for the whole process.
 */
fun composeReport(header: List<String>, log: List<String>?, redactor: Redactor, maxChars: Int = MAX_REPORT_CHARS): String {
    val top = header.joinToString("\n", postfix = "\n\n") { redactor.redact(it) }
    if (log == null) return top + LOG_WITHHELD + "\n"
    var room = maxChars - top.length - LOG_HEADING.length - 1 - leftOut(log.size).length
    val kept = ArrayDeque<String>()
    for (line in log.asReversed()) {
        val clean = redactor.redact(line)
        if (clean.length + 1 > room) break
        kept.addFirst(clean)
        room -= clean.length + 1
    }
    val cut = if (kept.size < log.size) leftOut(log.size - kept.size) else ""
    return top + LOG_HEADING + cut + kept.joinToString("") { "\n$it" } + "\n"
}

private fun leftOut(lines: Int) = "\n($lines older lines left out)"

/**
 * The address of a new issue on this app's GitHub with [summary] (the report's header) in its text and room for what
 * happened; GitHub refuses an address much over 8 KB, so the log itself is pasted by the player.
 */
fun newIssueUrl(summary: List<String>): String {
    val body = buildString {
        append("**What happened**\n\n\n**What you expected**\n\n\n**Report**\n")
        summary.forEach { append(it).append('\n') }
        append("\nThe full report, with the log, is on the clipboard: paste it here.\n")
    }
    return "$ISSUES_URL?body=" + URLEncoder.encode(body, "UTF-8").replace("+", "%20")
}

/**
 * One of Mudlet's profile items, as the engine's ProfileStore writes it: a QString in a QDataStream at Qt_5_12, its
 * length in bytes as a big-endian quint32 (0xFFFFFFFF for a null string), then UTF-16BE. Null if [bytes] is not one.
 */
fun readQString(bytes: ByteArray): String? {
    if (bytes.size < 4) return null
    val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
    val length = buffer.int.toLong() and 0xFFFFFFFFL
    if (length == 0xFFFFFFFFL) return ""
    if (length % 2 != 0L || length > bytes.size - 4) return null
    return String(bytes, 4, length.toInt(), Charsets.UTF_16BE)
}

const val ISSUES_URL = "https://github.com/Mudlet/android/issues/new"

// The player pastes the whole report into a GitHub issue, whose body GitHub refuses over 65,536 characters; the rest
// is room for the issue's own text and what the player writes in it
const val MAX_REPORT_CHARS = 60_000

private const val LOG_HEADING = "Log (newest last):"
const val LOG_WITHHELD = "Log: left out, as a saved password, login or game address could not be read to take it out of the log."
