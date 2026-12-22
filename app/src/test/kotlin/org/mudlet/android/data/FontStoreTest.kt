package org.mudlet.android.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

/** The fonts the player added: what is taken, why another is not, and that nothing is left of one that is not. */
class FontStoreTest {
    private val folder = Files.createTempDirectory("fonts").toFile()
    private var draws = true
    private val store = FontStore(File(folder, "fonts")) { draws }
    private val vera = File("src/main/assets/fonts/VeraMono.ttf").readBytes()
    private val ubuntu = File("src/main/assets/fonts/UbuntuMono-R.ttf").readBytes()

    @After
    fun cleanUp() {
        folder.deleteRecursively()
    }

    @Test
    fun aFontAddedIsACopyThereOnceHoweverOftenItIsAdded() {
        assertEquals(emptyList<String>(), store.ids())
        val id = added(vera)
        assertEquals(listOf(id), store.ids())
        assertTrue(store.file(id)!!.readBytes().contentEquals(vera))
        assertEquals("the same font", id, added(vera))
        val other = added(ubuntu)
        assertEquals(setOf(id, other), store.ids().toSet())

        assertTrue(store.remove(id))
        assertEquals(listOf(other), store.ids())
        assertTrue("one already gone", store.remove(id))
    }

    @Test
    fun aFontAddedAgainMendsItsDamagedCopy() {
        val id = added(vera)
        store.file(id)!!.writeText("damaged")
        assertEquals(id, added(vera))
        assertTrue(store.file(id)!!.readBytes().contentEquals(vera))
    }

    @Test
    fun aFileThatIsNoFontADamagedOneAndOneAndroidCannotDrawInAreRefused() {
        refused(FontStore.Refusal.NOT_A_FONT, "You see a brass lantern here.".toByteArray().inputStream())
        refused(FontStore.Refusal.NOT_A_FONT, ByteArray(0).inputStream())
        refused(FontStore.Refusal.DAMAGED, vera.copyOf(vera.size / 2).inputStream())
        draws = false
        refused(FontStore.Refusal.DAMAGED, vera.inputStream())
    }

    @Test
    fun aFontPastTheLargestIsRefusedAsSoonAsItIs() {
        var given = 0L
        val endless = object : InputStream() {
            override fun read(): Int = throw UnsupportedOperationException()

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                given += len
                return len
            }
        }
        refused(FontStore.Refusal.TOO_LARGE, endless)
        assertTrue("$given bytes read", given <= FontStore.MAX_BYTES + DEFAULT_BUFFER_SIZE)
    }

    @Test
    fun aFileThatCannotBeReadToItsEndIsRefused() {
        val broken = object : InputStream() {
            override fun read(): Int = throw IOException("the other app went away")
        }
        refused(FontStore.Refusal.NOT_COPIED, broken)
    }

    @Test
    fun onlyAnIdOfItsOwnNamesAFile() {
        for (id in listOf("", "../../shared_prefs/settings", "0123", "0123456789ABCDEF", "0123456789abcdef.font")) assertNull(id, store.file(id))
        assertEquals("0123456789abcdef.font", store.file("0123456789abcdef")?.name)
        // Nor is another file in the folder a font
        added(vera)
        File(folder, "fonts/notes.txt").writeText("x")
        assertEquals(1, store.ids().size)
    }

    private fun added(font: ByteArray) = (store.add(font.inputStream()) as FontStore.Added.Font).id

    private fun refused(why: FontStore.Refusal, file: InputStream) {
        assertEquals(FontStore.Added.Refused(why), store.add(file))
        assertFalse("$why: something of it is left", File(folder, "fonts").listFiles().orEmpty().isNotEmpty())
    }
}
