package org.mudlet.android.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer

/** What a font file says of itself, read from the fonts the app bundles and from damaged copies of them. */
class FontFileTest {
    private val fonts = File("src/main/assets/fonts").listFiles().orEmpty().filter { it.extension == "ttf" }.associateBy { it.nameWithoutExtension }
    private val vera = fonts.getValue("VeraMono").readBytes()

    @Test
    fun aFontIsCalledItsFamilyAndAnyStyleOfItsOwn() {
        assertEquals("Ubuntu Mono", FontFile.read(fonts.getValue("UbuntuMono-R"))?.name)
        // Whose plain style is "Roman"
        assertEquals("Bitstream Vera Sans Mono", read(vera)?.name)
        assertEquals("Ubuntu Mono Bold Italic", FontFile.read(fonts.getValue("UbuntuMono-BI"))?.name)
        assertEquals("Bitstream Vera Sans Mono Bold", FontFile.read(fonts.getValue("VeraMoBd"))?.name)
    }

    @Test
    fun aFontCutShortAnywhereIsNone() {
        assertNotNull(read(vera))
        val font = ByteBuffer.wrap(vera)
        val end = (12 until 12 + 16 * font.getShort(4) step 16).maxOf { font.getInt(it + 8) + font.getInt(it + 12) }
        assertNotNull("without the padding after its last table", read(vera.copyOf(end)))
        for (length in (0 until end step 97) + (end - 200 until end)) assertNull("the first $length bytes", read(vera.copyOf(length)))
    }

    @Test
    fun aFontWithoutATableThatDrawingNeedsIsNone() {
        for (table in listOf("cmap", "head", "hhea", "hmtx", "maxp", "glyf", "loca")) assertNull("no $table", read(with(table, "none")))
        // A table drawing does without
        assertNotNull(read(with("prep", "none")))
    }

    @Test
    fun aFontWithoutANameIsStillAFont() {
        val font = read(with("name", "none"))
        assertNotNull(font)
        assertNull(font?.name)
        // Nor does a list of names that points past its end make it none: the number of them, made the most
        val table = ByteBuffer.wrap(vera).getInt(recordOf("name") + 8)
        val endless = vera.copyOf().also { ByteBuffer.wrap(it).putShort(table + 2, -1) }
        assertNotNull(read(endless))
    }

    @Test
    fun aNameLosesWhatCouldTurnOrBreakTheTextAroundIt() {
        // The family in UTF-16 as Windows has it, its B and i now a line break and a mark that turns text to the left
        val family = "Bitstream Vera Sans Mono".toByteArray(Charsets.UTF_16BE)
        val turned = "\n\u202Etstream Vera Sans Mono".toByteArray(Charsets.UTF_16BE)
        val font = vera.copyOf()
        var at = 0
        var found = 0
        while (at <= font.size - family.size) {
            if (family.indices.all { font[at + it] == family[it] }) {
                turned.copyInto(font, at)
                found++
            }
            at++
        }
        assertTrue("the family's name in UTF-16 in the font", found > 0)
        assertEquals("tstream Vera Sans Mono", read(font)?.name)
    }

    private fun read(bytes: ByteArray) = FontFile.read(ByteBuffer.wrap(bytes))

    // Vera with its [table] called [name] instead
    private fun with(table: String, name: String): ByteArray {
        val font = vera.copyOf()
        name.toByteArray(Charsets.ISO_8859_1).copyInto(font, recordOf(table))
        return font
    }

    // Where Vera's list of tables has [table]
    private fun recordOf(table: String) = (12 until 12 + 16 * ByteBuffer.wrap(vera).getShort(4) step 16).single { String(vera, it, 4, Charsets.ISO_8859_1) == table }
}
