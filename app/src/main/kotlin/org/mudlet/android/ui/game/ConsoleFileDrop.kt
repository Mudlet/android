package org.mudlet.android.ui.game

import android.app.Activity
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mudlet.android.R
import org.mudlet.android.ui.EngineClient
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

/**
 * Files and links dragged from another app onto the main console, taken as desktop Mudlet's main console takes a drop:
 * each document copied into the cache under its own name ([DroppedFiles]), then the profile in front is sent `drop` with
 * the copies' paths, a link's text, and where it fell in the main window's pixels, for its `sysDropEvent` and
 * `sysDropUrlEvent`. [over] holds while a drag is over the console, for its outline.
 */
internal class ConsoleFileDrop(private val activity: Activity, private val scope: CoroutineScope) : DragAndDropTarget {
    /**
     * Where the console is: its top left in the Compose root ([inRoot]), its top left in the main window's area in screen
     * pixels ([inMain]), and the screen pixels to each of Mudlet's ([scale], null while Mudlet's are unknown).
     */
    class Place(val inRoot: Offset, val inMain: Offset, val scale: Double?)

    var place: Place? = null

    var over by mutableStateOf(false)
        private set

    fun accepts(event: DragAndDropEvent) = event.mimeTypes().isNotEmpty()

    override fun onDrop(event: DragAndDropEvent): Boolean {
        over = false
        val drag = event.toAndroidDragEvent()
        val clip = drag.clipData ?: return false
        val items = List(clip.itemCount, clip::getItemAt)
        val (files, others) = items.partition { it.uri?.scheme == ContentResolver.SCHEME_CONTENT }
        val documents = files.map { it.uri }
        // A document's own item may carry its name as text, which is no link
        val text = others.firstNotNullOfOrNull { item -> item.text?.toString() ?: item.uri?.toString() }.orEmpty().take(0)
        if (documents.isEmpty() && text.isEmpty()) return false
        val (x, y) = mudletPoint(Offset(drag.x, drag.y))
        val session = EngineClient.front
        val context = activity.applicationContext
        // Held until the copies are made, which are all the engine reads
        val permissions = if (documents.isEmpty()) null else activity.requestDragAndDropPermissions(drag)
        scope.launch {
            val copies = try {
                withContext(Dispatchers.IO) { DroppedFiles.copy(context, documents) }
            } finally {
                permissions?.release()
            }
            if (copies == null) {
                Toast.makeText(context, R.string.game_drop_failed, Toast.LENGTH_LONG).show()
            } else {
                session.drop(copies.map(File::getPath), text, x, y)
            }
        }
        return true
    }

    override fun onEntered(event: DragAndDropEvent) {
        over = true
    }

    override fun onExited(event: DragAndDropEvent) {
        over = false
    }

    override fun onEnded(event: DragAndDropEvent) {
        over = false
    }

    // Desktop's point is in its main console's widget, which is the whole main window's area, borders and all
    private fun mudletPoint(inRoot: Offset): Pair<Int, Int> {
        val place = place ?: return 0 to 0
        val scale = place.scale ?: return 0 to 0
        val inMain = inRoot - place.inRoot + place.inMain
        return (inMain.x / scale).roundToInt() to (inMain.y / scale).roundToInt()
    }
}

/** Documents dropped on the main console, copied where the engine can read them. */
internal object DroppedFiles {
    private const val TAG = "DroppedFiles"

    fun folder(context: Context) = File(context.cacheDir, "dropped-files")

    /**
     * Each of [uris] copied into a folder of its own in the cache, under the name the document has, in place of the
     * copies of earlier drops, whose events have run; null if one cannot be read.
     */
    fun copy(context: Context, uris: List<Uri>): List<File>? {
        val root = folder(context)
        return try {
            root.deleteRecursively()
            uris.mapIndexed { n, uri ->
                val copy = File(File(root, n.toString()).apply { mkdirs() }, nameOf(context, uri))
                val input = context.contentResolver.openInputStream(uri) ?: throw IOException("no stream")
                input.use { from -> copy.outputStream().use { from.copyTo(it) } }
                copy
            }
        } catch (e: IOException) {
            Log.w(TAG, "a dropped file could not be copied: ${e.javaClass.simpleName}")
            null
        } catch (e: SecurityException) {
            Log.w(TAG, "a dropped file could not be read: ${e.javaClass.simpleName}")
            null
        }
    }

    // packageDrop and the packages that take a drop know a file by its suffix; a document with no usable name is named
    // for its media type
    private fun nameOf(context: Context, uri: Uri): String {
        val shown = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        } catch (e: IllegalArgumentException) {
            null
        }
        shown?.substringAfterLast('/')?.takeIf { it.isNotBlank() && it != "." && it != ".." }?.let { return "dropped" }
        val suffix = context.contentResolver.getType(uri)?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        return if (suffix == null) "dropped" else "dropped.$suffix"
    }
}
