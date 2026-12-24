package app.jaecoo.extension.cluster;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

/**
 * Starts Google Maps' car screen in its default camera: 3D, turned the way the car drives.
 *
 * The compass on the car screen steps through 3D, north-up and route overview, and Maps keeps the
 * last one for good: one stray tap and the map stays flat, also after Maps restarts. Maps reads the
 * two keys when it builds its car screen, so the patch calls {@link #reset(Context)} when the
 * projection service is created, before that. The compass still works until the service goes away.
 * Phone Maps reads the same keys, so its navigation starts in 3D too.
 */
public final class CarCamera {

    /** Maps' own settings file; its keys are plain names, not obfuscated. */
    static final String PREFS = "settings_preference";

    /** Both off, or missing, means 3D. */
    static final String[] FLAT_KEYS = {
        "north_up_preferred",
        "compass_overview_preferred",
    };

    private CarCamera() {}

    /** Forgets the camera picked with the compass. Never breaks the app: a failure is only logged. */
    public static void reset(Context context) {
        try {
            SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (clearFlat(prefs)) {
                Log.i(ClusterChrome.TAG, "car screen camera back to 3D");
            }
        } catch (Throwable t) {
            Log.w(ClusterChrome.TAG, "CarCamera failed", t);
        }
    }

    /** Turns off the {@link #FLAT_KEYS} that are on; true when there was one. */
    static boolean clearFlat(SharedPreferences prefs) {
        SharedPreferences.Editor editor = null;
        for (String key : FLAT_KEYS) {
            if (prefs.getBoolean(key, false)) {
                if (editor == null) {
                    editor = prefs.edit();
                }
                editor.putBoolean(key, false);
            }
        }
        if (editor == null) {
            return false;
        }
        editor.apply();
        return true;
    }
}
