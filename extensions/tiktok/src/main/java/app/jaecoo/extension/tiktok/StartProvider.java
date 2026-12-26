package app.jaecoo.extension.tiktok;

import android.annotation.TargetApi;
import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

/**
 * Starts with TikTok's process (a provider is created before any activity) to give its own screen the audio focus.
 * Holds no data. Any failure is only logged.
 */
@TargetApi(Build.VERSION_CODES.O)
public final class StartProvider extends ContentProvider {

    @Override
    public boolean onCreate() {
        try {
            AppAudioFocus.watch((Application) getContext().getApplicationContext());
        } catch (Throwable t) {
            Log.w(Embed.TAG, "no audio focus for the app", t);
        }
        return true;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
