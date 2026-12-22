package org.mudlet.android.ui

import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.AndroidFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontLoadingStrategy
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mudlet.android.data.FontFile
import org.mudlet.android.data.FontStore
import org.mudlet.android.data.Settings
import org.mudlet.android.data.fromOtherApp
import java.io.File
import java.io.IOException

/** The printable ASCII characters, whose average width stands for a character's in a font of many widths. */
internal val AVERAGE_SAMPLE = (' '..'~').joinToString("")

/**
 * A font the game's text can be drawn in, [id] in [Settings.consoleFont], called [name], or null for the device's own
 * and for one that gives itself no name. In one not [monospaced] a console's columns are counted by an average
 * character, so what a game lines up with spaces does not line up. A script window's rows are [rowHeight] apart.
 */
class ConsoleFont internal constructor(
    val id: String,
    val name: String?,
    val family: FontFamily,
    val monospaced: Boolean = true,
    val rowHeight: TextUnit = 1.2.em,
    private val features: String? = null,
) {
    fun style(size: TextUnit) = TextStyle(fontFamily = family, fontSize = size, fontFeatureSettings = features)

    /** The characters whose average width is a column's, [monospace] where all are as wide. */
    fun widthSample(monospace: String) = if (monospaced) monospace else AVERAGE_SAMPLE
}

/**
 * The fonts to choose from for the game's text, and the one chosen. They are the device's own monospace, the two
 * monospaced ones Mudlet's desktop app has, from the app's assets, and those the player added ([FontStore]).
 *
 * A character a font lacks is drawn in the device's monospace, or in the font Android draws it in where that lacks it
 * too, as wide as those have it: Bitstream Vera Sans Mono has no Greek nor Cyrillic, and is as wide as the device's.
 */
object ConsoleFonts {
    // The ids Settings.consoleFont stores, beside Settings.DEVICE_FONT; an added font's is ADDED and its FontStore id
    const val VERA = "bitstreamVeraSansMono"
    const val UBUNTU = "ubuntuMono"
    const val ADDED = "added:"

    val DEVICE = ConsoleFont(Settings.DEVICE_FONT, null, FontFamily.Monospace)

    // What Android calls its monospace, whose fallbacks a font gets
    private const val MONOSPACE = "monospace"

    // Desktop's console draws each character by itself, so no two of a programming font's join into one sign
    private const val NO_LIGATURES = "'liga' 0, 'clig' 0, 'calt' 0"

    // A trial's text size, and how far from it a sound font's widths and heights stay
    private const val TRIAL_PX = 100f
    private val TRIAL_WIDTHS = 5f..300f
    private val TRIAL_HEIGHTS = 20f..500f
    private const val TRIAL_TEXT = "Mudlet"

    // Under a thousandth of the size: a font's own rounding of its widths
    private const val SAME_WIDTH_PX = 0.1f

    private const val TAG = "ConsoleFonts"

    private lateinit var store: FontStore
    private var bundled = emptyList<ConsoleFont>()

    // The fonts added that were opened, null for one that cannot be; on the main thread
    private val opened = HashMap<String, ConsoleFont?>()

    // Read by what draws an added font, so that it is drawn again as one is added or removed
    private var changes by mutableIntStateOf(0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** What came of the last font added or removed, for the list of fonts to say, which may have closed meanwhile; null once it has. */
    var outcome by mutableStateOf<Outcome?>(null)
        private set

    sealed interface Outcome {
        data object Adding : Outcome

        /** A font added, called [name], or null for one that gives itself none. */
        data class Added(val name: String?) : Outcome

        data class Removed(val name: String?) : Outcome

        data class Refused(val why: FontStore.Refusal) : Outcome
    }

    fun init(context: Context) {
        if (bundled.isNotEmpty()) return
        val assets = context.applicationContext.assets
        bundled = listOf(
            ConsoleFont(VERA, "Bitstream Vera Sans Mono", bundled(assets, "VeraMono", "VeraMoBd", "VeraMoIt", "VeraMoBI")),
            // As narrow as half its height, where the others are three fifths: rows as far apart as theirs for columns
            // as wide, which is its own line height
            ConsoleFont(UBUNTU, "Ubuntu Mono", bundled(assets, "UbuntuMono-R", "UbuntuMono-B", "UbuntuMono-RI", "UbuntuMono-BI"), rowHeight = 1.em),
        )
        store = FontStore(File(context.applicationContext.filesDir, FontStore.FOLDER)) { trial(it) }
    }

    /** The font chosen, or the device's while that one is [lost]. */
    val current: ConsoleFont get() = find(Settings.consoleFont.value) ?: DEVICE

    /** Whether the font chosen is gone or cannot be opened, as after a restore that did not bring it. */
    val lost: Boolean get() = find(Settings.consoleFont.value) == null

    /** The player knows that the font is [lost]: the device's is the choice from now on. */
    fun lostTold() {
        if (lost) Settings.consoleFont.reset()
    }

    /** The ids to choose from: the device's, Mudlet's and those added. */
    fun choices(): List<String> {
        changes
        return listOf(DEVICE.id) + bundled.map { it.id } + store.ids().map { ADDED + it }
    }

    /** The font [id], or null for one that is not there or cannot be opened. */
    fun find(id: String): ConsoleFont? {
        changes
        if (id == DEVICE.id) return DEVICE
        bundled.firstOrNull { it.id == id }?.let { return it }
        if (!id.startsWith(ADDED)) return null
        // Not getOrPut, which takes a null for none
        if (id !in opened) opened[id] = store.file(id.removePrefix(ADDED))?.let { open(id, it) }
        return opened[id]
    }

    /**
     * The font of Mudlet's a script window in the family [name] is drawn in, null for one drawn in a font of the
     * device's. Bitstream Vera Sans Mono is what the engine gives every window no script gave a font, for which the
     * device's own monospace stands in until the player picks Vera.
     */
    fun forWindow(name: String): ConsoleFont? = bundled.firstOrNull { it.name.equals(name, ignoreCase = true) }?.takeIf { it.id != VERA || it.id == current.id }

    /**
     * Adds the font at [uri], another app's, and chooses it, unless the player chose another while it was copied;
     * [outcome] says how it went.
     */
    fun add(context: Context, uri: Uri) {
        if (outcome == Outcome.Adding) return
        outcome = Outcome.Adding
        val chosen = Settings.consoleFont.value
        val resolver = context.applicationContext.contentResolver
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                try {
                    fromOtherApp { resolver.openInputStream(uri)?.use(store::add) }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                } ?: FontStore.Added.Refused(FontStore.Refusal.NOT_COPIED)
            }
            outcome = when (added) {
                is FontStore.Added.Font -> {
                    val id = ADDED + added.id
                    opened.remove(id)
                    changes++
                    if (Settings.consoleFont.value == chosen) Settings.consoleFont.set(id)
                    Outcome.Added(find(id)?.name)
                }

                is FontStore.Added.Refused -> {
                    // Nothing of the file: its name is the player's
                    Log.w(TAG, "a font was not added: ${added.why}")
                    Outcome.Refused(added.why)
                }
            }
        }
    }

    /** Removes the font added as [id], but not while another is copied; the device's is chosen where that one was. */
    fun remove(id: String) {
        if (outcome == Outcome.Adding) return
        val name = find(id)?.name
        if (!store.remove(id.removePrefix(ADDED))) return
        if (Settings.consoleFont.value == id) Settings.consoleFont.reset()
        opened.remove(id)
        changes++
        outcome = Outcome.Removed(name)
    }

    /** Forgets [outcome] as the list that says it closes; a font still being added goes on. */
    fun outcomeTold() {
        if (outcome != Outcome.Adding) outcome = null
    }

    /** Opens the fonts again as they are next drawn, as a start of the app does. */
    @VisibleForTesting
    internal fun forgetOpened() {
        opened.clear()
        changes++
    }

    private fun bundled(assets: AssetManager, regular: String, bold: String, italic: String, boldItalic: String): FontFamily {
        fun face(file: String, weight: FontWeight, style: FontStyle) = LoadedFont(file, weight, style) {
            Typeface.Builder(assets, "fonts/$file.ttf").setFallback(MONOSPACE).build()
        }
        return FontFamily(
            face(regular, FontWeight.Normal, FontStyle.Normal),
            face(bold, FontWeight.Bold, FontStyle.Normal),
            face(italic, FontWeight.Normal, FontStyle.Italic),
            face(boldItalic, FontWeight.Bold, FontStyle.Italic),
        )
    }

    private fun open(id: String, file: File): ConsoleFont? {
        val name = (FontFile.read(file) ?: return null).name
        // Without a fallback first: with one, Android gives that for a file it cannot open
        Typeface.Builder(file).build() ?: return null
        val typeface = Typeface.Builder(file).setFallback(MONOSPACE).build() ?: return null
        val widths = asciiWidths(typeface)
        // Bold and italic are made from its one face, as for the device's own monospace where that has one
        val family = FontFamily(LoadedFont(id, FontWeight.Normal, FontStyle.Normal) { typeface })
        return ConsoleFont(id, name, family, monospaced = widths.max() - widths.min() < SAME_WIDTH_PX, features = NO_LIGATURES)
    }

    private fun trialPaint(typeface: Typeface) = Paint(Paint.LINEAR_TEXT_FLAG or Paint.SUBPIXEL_TEXT_FLAG).also {
        it.typeface = typeface
        it.textSize = TRIAL_PX
        // As it is drawn: a sign two characters join into has the width of both
        it.fontFeatureSettings = NO_LIGATURES
    }

    private fun asciiWidths(typeface: Typeface) = FloatArray(AVERAGE_SAMPLE.length).also { trialPaint(typeface).getTextWidths(AVERAGE_SAMPLE, it) }

    // Whether text comes out in the font [file], of a size that text has
    private fun trial(file: File): Boolean {
        val typeface = Typeface.Builder(file).build() ?: return false
        if (asciiWidths(typeface).average().toFloat() !in TRIAL_WIDTHS) return false
        val paint = trialPaint(typeface)
        val metrics = paint.fontMetrics
        if (metrics.descent - metrics.ascent !in TRIAL_HEIGHTS) return false
        val bitmap = createBitmap(paint.measureText(TRIAL_TEXT).toInt().coerceIn(1, 2000), (metrics.descent - metrics.ascent).toInt(), Bitmap.Config.ALPHA_8)
        Canvas(bitmap).drawText(TRIAL_TEXT, 0f, -metrics.ascent, paint)
        val drawn = !bitmap.sameAs(createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ALPHA_8))
        bitmap.recycle()
        return drawn
    }
}

/** A face of a family, [key] its file's, that [load] opens: Compose's own fonts of a file take no fallback of ours. */
private class LoadedFont(private val key: String, override val weight: FontWeight, override val style: FontStyle, private val load: () -> Typeface?) : AndroidFont(FontLoadingStrategy.Blocking, Loader, FontVariation.Settings()) {
    // Compose keeps the typefaces it made by their font
    override fun equals(other: Any?) = other is LoadedFont && key == other.key

    override fun hashCode() = key.hashCode()

    private object Loader : TypefaceLoader {
        override fun loadBlocking(context: Context, font: AndroidFont) = (font as LoadedFont).load()

        override suspend fun awaitLoad(context: Context, font: AndroidFont) = loadBlocking(context, font)
    }
}
