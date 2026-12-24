package app.jaecoo.extension.waze;

import android.content.ContentProviderClient;
import android.content.Context;
import android.net.Uri;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.net.URL;

/**
 * Waze downloads voice packs (and map cars) with Android's DownloadManager, and only saves the picked
 * voice once the pack is there. Jaecoo head units ship without the system app behind DownloadManager
 * ({@code com.android.providers.downloads}), so the pick was silently lost. On such a device this
 * downloads the file itself. Never throws.
 */
public final class WazeVoiceDownload {

    private static final String TAG = "ApkPatches";
    private static final String DOWNLOADS_AUTHORITY = "downloads";

    private WazeVoiceDownload() {
    }

    /**
     * Called by the patch at the start of Waze's suspending {@code download(from, to)}.
     *
     * @return non-null when the file is in place (Waze takes it as success); null to let Waze go on with
     *         DownloadManager. Both arguments are null when the coroutine resumes.
     */
    public static Object download(Uri from, Uri to) {
        if (from == null || to == null) {
            return null;
        }
        try {
            if (hasDownloadProvider()) {
                return null;
            }
            String scheme = from.getScheme();
            if (!"https".equalsIgnoreCase(scheme) || !"file".equals(to.getScheme()) || to.getPath() == null) {
                Log.w(TAG, "no DownloadManager on this device, unsupported download scheme " + scheme);
                return null;
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                Log.w(TAG, "no DownloadManager on this device, download asked on the main thread");
                return null;
            }
            long size = VoicePackHttp.download(new URL(from.toString()), new File(to.getPath()));
            Log.i(TAG, "no DownloadManager on this device, downloaded " + to.getLastPathSegment() + " (" + size + " bytes)");
            return Boolean.TRUE;
        } catch (Throwable t) {
            Log.w(TAG, "download without DownloadManager failed: " + t);
            return null;
        }
    }

    /** Asks for the provider the way DownloadManager does; true when unsure, so Waze keeps its own way. */
    private static boolean hasDownloadProvider() throws Exception {
        Context app = (Context) Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication").invoke(null);
        if (app == null) {
            return true;
        }
        try {
            ContentProviderClient client =
                    app.getContentResolver().acquireUnstableContentProviderClient(DOWNLOADS_AUTHORITY);
            if (client == null) {
                return false;
            }
            client.close();
            return true;
        } catch (SecurityException e) {
            return true;
        }
    }
}
