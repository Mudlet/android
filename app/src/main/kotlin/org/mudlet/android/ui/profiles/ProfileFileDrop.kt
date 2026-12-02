package org.mudlet.android.ui.profiles

import android.app.Activity
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.mimeTypes
import androidx.compose.ui.draganddrop.toAndroidDragEvent
import org.mudlet.android.R
import org.mudlet.android.data.ProfileArchive

/**
 * Takes a profile's .zip dragged from another app, the Files app say, as opening the file with Mudlet does
 * ([Imports.open]): what it holds is shown, and it is imported only once the player confirms. [over] holds while a drag
 * that may hold one is over its target. A drop of more than one file takes none.
 */
internal class ProfileFileDrop(private val activity: Activity) : DragAndDropTarget {
    var over by mutableStateOf(false)
        private set

    fun accepts(event: DragAndDropEvent) = event.mimeTypes().any { it in ProfileArchive.MIME_TYPES && it != ProfileArchive.MIME_TYPE }

    override fun onDrop(event: DragAndDropEvent): Boolean {
        over = false
        val drag = event.toAndroidDragEvent()
        val uri = drag.clipData?.getItemAt(0)?.uri ?: return false
        // Kept for as long as the Activity lives: the import reads the file again once the player confirms
        activity.requestDragAndDropPermissions(drag)
        if (Imports.open(activity.applicationContext, uri)) return true
        Toast.makeText(activity, R.string.profile_drop_busy, Toast.LENGTH_LONG).show()
        return false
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
}
