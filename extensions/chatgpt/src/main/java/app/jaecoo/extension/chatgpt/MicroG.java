package app.jaecoo.extension.chatgpt;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.util.Log;

/**
 * Answers ChatGPT's "is Google Play services available?" question for microG RE.
 *
 * <p>The patch replaces the body of the Play services library's
 * {@code isGooglePlayServicesAvailable(Context, int)} with a call to {@link #availability(Context)}.
 * The library would otherwise check that the GMS package carries Google's certificate, which
 * microG RE does not, and answer {@code SERVICE_INVALID} (9), so ChatGPT would never reach
 * microG's Google sign-in. See docs/chatgpt.md.
 *
 * <p>Never throws: any failure is answered as "service missing", which ChatGPT already handles
 * (it is what it sees today on a head unit without Play services).
 */
public final class MicroG {

    /** Package of microG RE as distributed by the JaecooServer store. */
    public static final String PACKAGE = "app.revanced.android.gms";

    /** ConnectionResult codes, written out so they do not depend on the Play services stub. */
    static final int SUCCESS = 0;
    static final int SERVICE_MISSING = 1;
    static final int SERVICE_DISABLED = 3;

    private static final String TAG = "ApkPatches";

    private static int lastLogged = -1;

    private MicroG() {
    }

    /** ConnectionResult for microG RE on this device: installed and enabled, missing, or disabled. */
    public static int availability(Context context) {
        int result;
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(PACKAGE, 0);
            result = status(true, info.enabled);
        } catch (PackageManager.NameNotFoundException e) {
            result = status(false, false);
        } catch (Throwable t) {
            result = status(false, false);
            log("microG check failed, treating as missing", t);
        }
        if (result != lastLogged) {
            lastLogged = result;
            log("microG availability " + result, null);
        }
        return result;
    }

    /** Pure mapping, kept apart so it can be tested without an Android framework. */
    static int status(boolean installed, boolean enabled) {
        if (!installed) {
            return SERVICE_MISSING;
        }
        return enabled ? SUCCESS : SERVICE_DISABLED;
    }

    private static void log(String message, Throwable t) {
        try {
            if (t == null) {
                Log.i(TAG, message);
            } else {
                Log.w(TAG, message, t);
            }
        } catch (Throwable ignored) {
            // Logging must never be the reason we crash (e.g. JVM unit tests on stub android.jar).
        }
    }
}
