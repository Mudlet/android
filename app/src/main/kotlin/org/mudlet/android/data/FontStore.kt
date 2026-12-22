package org.mudlet.android.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest

/**
 * The fonts the player added for the game's text, copies in [folder], each named by its contents, so the same one
 * added again is the one there is. [draws] is Android's trial of one: whether text can be drawn in it.
 */
class FontStore(private val folder: File, private val draws: (File) -> Boolean) {
    /** Why a file was not added. */
    enum class Refusal { NOT_A_FONT, DAMAGED, TOO_LARGE, NOT_COPIED }

    sealed interface Added {
        data class Font(val id: String) : Added

        data class Refused(val why: Refusal) : Added
    }

    /** The file of the font [id], there or not; null for what is no id, which a restored setting could hold. */
    fun file(id: String): File? = if (ID.matches(id)) File(folder, id + EXTENSION) else null

    /** The ids of the fonts added, the first added first. */
    fun ids(): List<String> = folder.listFiles().orEmpty()
        .filter { it.isFile && it.name.endsWith(EXTENSION) && ID.matches(it.name.removeSuffix(EXTENSION)) }
        .sortedWith(compareBy<File> { it.lastModified() }.thenBy { it.name })
        .map { it.name.removeSuffix(EXTENSION) }

    /** Copies and tries the font [input] gives. */
    @Synchronized
    fun add(input: InputStream): Added {
        val copy = File(folder, COPY)
        try {
            folder.mkdirs()
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            copy.outputStream().use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    size += read
                    if (size > MAX_BYTES) return Added.Refused(Refusal.TOO_LARGE)
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                }
            }
            if (!FontFile.startsAsFont(copy)) return Added.Refused(Refusal.NOT_A_FONT)
            if (FontFile.read(copy) == null || !draws(copy)) return Added.Refused(Refusal.DAMAGED)
            val id = digest.digest().take(ID_BYTES).joinToString("") { "%02x".format(it) }
            val file = File(folder, id + EXTENSION)
            // Over one of the same contents, which may have been damaged since
            if (!copy.renameTo(file)) return Added.Refused(Refusal.NOT_COPIED)
            return Added.Font(id)
        } catch (_: IOException) {
            return Added.Refused(Refusal.NOT_COPIED)
        } finally {
            copy.delete()
        }
    }

    /** Whether the font [id] is gone. */
    fun remove(id: String): Boolean {
        val file = file(id) ?: return true
        return file.delete() || !file.exists()
    }

    companion object {
        /** The folder in the app's files. */
        const val FOLDER = "fonts"

        /** The largest font taken: the Chinese, Japanese and Korean ones are 10 to 25 MB. */
        const val MAX_BYTES = 32L * 1024 * 1024

        private const val EXTENSION = ".font"
        private const val COPY = "adding"
        private const val ID_BYTES = 8
        private val ID = Regex("[0-9a-f]{${ID_BYTES * 2}}")
    }
}
