package org.mudlet.android.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import java.io.IOException

/**
 * [call] on another app's ContentProvider, which hands over or takes the files the picker and a drop name: Binder
 * rethrows here the RuntimeExceptions a Parcel carries (IllegalStateException, IllegalArgumentException,
 * UnsupportedOperationException, ...) that the provider threw, its failure rather than the app's, so each comes out as
 * an IOException, which every caller already handles. A SecurityException, which Android documents for these calls,
 * stays as it is.
 */
internal inline fun <T> fromOtherApp(call: () -> T): T = try {
    call()
} catch (e: SecurityException) {
    throw e
} catch (e: RuntimeException) {
    throw IOException(e.message ?: e.toString(), e)
}

/** The name another app gives the document at [uri], null where it gives none; failing as [fromOtherApp] does. */
internal fun displayName(resolver: ContentResolver, uri: Uri): String? = fromOtherApp {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) cursor.getString(0) else null
    }
}
