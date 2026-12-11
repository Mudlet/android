package org.mudlet.android.data;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

/**
 * Another app's provider that fails each call with a RuntimeException, as a broken cloud drive's can (OtherAppsTest).
 * Java, not Kotlin: it runs in the test APK's own process, which has no Kotlin library, as the tests' code reaches the
 * libraries through the app's process alone.
 */
public class FailingProvider extends ContentProvider {
    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        throw fail();
    }

    @Override
    public String getType(Uri uri) {
        throw fail();
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) {
        throw fail();
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw fail();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw fail();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw fail();
    }

    // One of the exceptions a Parcel carries back to the app's process, so the app sees it as the provider threw it
    private static IllegalStateException fail() {
        return new IllegalStateException("the provider failed");
    }
}
