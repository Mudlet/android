package org.mudlet.android.data

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * A `.ttf` or `.otf` font, as far as its tables say: that it is one, whole, and its [name], which Android has no way
 * to ask for; null for one without a name.
 */
class FontFile private constructor(val name: String?) {
    companion object {
        private const val TRUETYPE = 0x00010000
        private const val HEAD_MAGIC = 0x5F0F3CF5
        private const val TABLE_RECORD = 16
        private const val NAME_RECORD = 12
        private const val LONGEST_NAME = 60

        private const val FAMILY = 1
        private const val STYLE = 2
        private const val TYPOGRAPHIC_FAMILY = 16
        private const val TYPOGRAPHIC_STYLE = 17

        // What a font calls its plain style
        private val PLAIN = setOf("regular", "roman", "book", "normal")

        private const val WINDOWS = 3
        private const val ENGLISH = 0x409

        // What drawing any text needs, but for the outlines, which are either glyf's or CFF's
        private val NEEDED = listOf("cmap", "head", "hhea", "hmtx", "maxp")

        // The start of a font: its version, and an old Mac's
        private val VERSIONS = setOf(TRUETYPE, tag("OTTO"), tag("true"))

        private fun tag(name: String) = name.fold(0) { n, c -> n shl 8 or c.code }

        /** Whether [file]'s first bytes say it is a font, whole or damaged. */
        fun startsAsFont(file: File) = RandomAccessFile(file, "r").use { it.length() >= Int.SIZE_BYTES && it.readInt() in VERSIONS }

        /** The font in [file], or null for one that is none, is cut short or lacks what drawing needs. */
        fun read(file: File): FontFile? = try {
            RandomAccessFile(file, "r").use { read(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) }
        } catch (_: IOException) {
            null
        }

        fun read(font: ByteBuffer): FontFile? = try {
            tables(font)?.let { FontFile(nameIn(it["name"])) }
        } catch (_: IndexOutOfBoundsException) {
            // An offset in the file that points past what holds it
            null
        }

        private fun tables(font: ByteBuffer): Map<String, ByteBuffer>? {
            if (font.limit() < TABLE_RECORD || font.getInt(0) !in VERSIONS) return null
            val tables = HashMap<String, ByteBuffer>()
            for (i in 0 until font.ushort(4)) {
                val record = TABLE_RECORD * i + 12
                val name = String(CharArray(4) { Char(font.get(record + it).toInt() and 0xFF) })
                val offset = font.getInt(record + 8).toLong() and 0xFFFFFFFF
                val length = font.getInt(record + 12).toLong() and 0xFFFFFFFF
                if (offset + length > font.limit()) return null
                tables[name] = font.part(offset.toInt(), length.toInt())
            }
            val outlines = ("glyf" in tables && "loca" in tables) || "CFF " in tables || "CFF2" in tables
            val head = tables["head"] ?: return null
            return tables.takeIf { outlines && it.keys.containsAll(NEEDED) && head.getInt(12) == HEAD_MAGIC && head.ushort(18) in 16..16384 }
        }

        // The family's name, and its style where that is not the plain one: as the font's own list in English has them,
        // else in the first language it has them in
        private fun nameIn(table: ByteBuffer?): String? {
            if (table == null || table.limit() < 6) return null
            val texts = table.ushort(4)
            val names = HashMap<Int, String>()
            val english = HashSet<Int>()
            for (i in 0 until table.ushort(2)) {
                val record = NAME_RECORD * i + 6
                val platform = table.ushort(record)
                val id = table.ushort(record + 6)
                val best = platform == WINDOWS && table.ushort(record + 4) == ENGLISH
                if (id !in NAMES || id in english || (id in names && !best)) continue
                val bytes = ByteArray(table.ushort(record + 8))
                val text = table.part(texts + table.ushort(record + 10), bytes.size)
                text.get(bytes)
                names[id] = shown(String(bytes, if (platform == 1) Charsets.ISO_8859_1 else Charsets.UTF_16BE)) ?: continue
                if (best) english += id
            }
            val family = names[TYPOGRAPHIC_FAMILY] ?: names[FAMILY] ?: return null
            val style = (names[TYPOGRAPHIC_STYLE] ?: names[STYLE])?.takeUnless { it.lowercase() in PLAIN }
            return if (style == null) family else "$family $style"
        }

        private val NAMES = setOf(FAMILY, STYLE, TYPOGRAPHIC_FAMILY, TYPOGRAPHIC_STYLE)

        // The file is anyone's: no line breaks nor marks that turn the text around it, and no longer than a row
        private fun shown(name: String): String? = name.filterNot { it.isISOControl() || it.category == CharCategory.FORMAT }.trim().take(LONGEST_NAME).ifEmpty { null }

        private fun ByteBuffer.ushort(at: Int) = getShort(at).toInt() and 0xFFFF

        // Not slice(offset, length), which came with Android 14
        private fun ByteBuffer.part(offset: Int, length: Int): ByteBuffer {
            if (offset < 0 || length < 0 || offset > limit() - length) throw IndexOutOfBoundsException()
            val whole = duplicate()
            whole.position(offset)
            whole.limit(offset + length)
            return whole.slice()
        }
    }
}
