package app.jaecoo.extension.cluster;

import android.content.Context;
import android.os.Binder;
import android.util.Log;

import java.lang.reflect.Method;

/**
 * Lets JaecooApp drive Google Maps' Android Auto projection services (the map drawn into a
 * Surface that JaecooApp hands over, for a home-screen card). Maps only lets a caller signed by
 * Google, or holding the system permission CAPTURE_VIDEO_OUTPUT, use those services; the patch
 * calls {@link #allowed()} at the top of that check and returns early when it says true.
 * See ../JaecooApp/docs/gmaps-embed-research.md.
 *
 * Nothing here may break the app: any failure means "not allowed", and Maps' own check runs.
 */
public final class ProjectionGate {

    /** Packages that may drive the projection services. */
    static final String[] ALLOWED_PACKAGES = {
        "com.example.jaecooapp",
    };

    private static volatile boolean loggedError;

    private ProjectionGate() {}

    /** True when the current binder caller is one of {@link #ALLOWED_PACKAGES}. */
    public static boolean allowed() {
        try {
            Context context = application();
            if (context == null) {
                return false;
            }
            String[] packages = context.getPackageManager().getPackagesForUid(Binder.getCallingUid());
            boolean ok = isAllowed(packages);
            if (ok) {
                Log.i(ClusterChrome.TAG, "projection caller allowed uid=" + Binder.getCallingUid());
            }
            return ok;
        } catch (Throwable t) {
            if (!loggedError) {
                loggedError = true;
                Log.w(ClusterChrome.TAG, "ProjectionGate failed", t);
            }
            return false;
        }
    }

    static boolean isAllowed(String[] packages) {
        if (packages == null) {
            return false;
        }
        for (String pkg : packages) {
            for (String allowed : ALLOWED_PACKAGES) {
                if (allowed.equals(pkg)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Context application() throws Exception {
        Class<?> activityThread = Class.forName("android.app.ActivityThread");
        Method current = activityThread.getMethod("currentApplication");
        return (Context) current.invoke(null);
    }
}
