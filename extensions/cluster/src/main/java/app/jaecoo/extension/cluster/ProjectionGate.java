package app.jaecoo.extension.cluster;

import android.content.Context;
import android.os.Binder;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Lets JaecooApp drive Google Maps' Android Auto projection services (the map drawn into a
 * Surface that JaecooApp hands over, for a home-screen card). Maps only lets a caller signed by
 * Google, or holding the system permission CAPTURE_VIDEO_OUTPUT, use those services; the patch
 * calls {@link #allowed()} at the top of that check and returns early when it says true.
 * See ../JaecooApp/docs/gmaps-embed-research.md.
 *
 * Waze and VIETMAP LIVE have no such service: their Android Auto side is the Car App Library
 * ({@code androidx.car.app.CarAppService}), whose handshake asks the app's HostValidator about the
 * host. The patch asks {@link #allowedHost(Object)} too when the validator says no, so JaecooApp
 * can act as the template host and draw the app's map Surface in a card.
 *
 * Nothing here may break the app: any failure means "not allowed", and the app's own check runs.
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

    /**
     * True when the Car App Library {@code HostInfo} (package name + uid; R8 may rename the class
     * and its fields, so they are found by type) names one of {@link #ALLOWED_PACKAGES} and that
     * package really belongs to the uid.
     */
    public static boolean allowedHost(Object hostInfo) {
        try {
            if (hostInfo == null) {
                return false;
            }
            String packageName = null;
            Integer uid = null;
            for (Field field : hostInfo.getClass().getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (field.getType() == String.class && packageName == null) {
                    field.setAccessible(true);
                    packageName = (String) field.get(hostInfo);
                } else if (field.getType() == int.class && uid == null) {
                    field.setAccessible(true);
                    uid = field.getInt(hostInfo);
                }
            }
            if (packageName == null || uid == null) {
                return false;
            }
            Context context = application();
            if (context == null) {
                return false;
            }
            String[] uidPackages = context.getPackageManager().getPackagesForUid(uid);
            boolean ok = isAllowedHost(packageName, uidPackages);
            if (ok) {
                Log.i(ClusterChrome.TAG, "car app host allowed " + packageName + " uid=" + uid);
            }
            return ok;
        } catch (Throwable t) {
            if (!loggedError) {
                loggedError = true;
                Log.w(ClusterChrome.TAG, "ProjectionGate host check failed", t);
            }
            return false;
        }
    }

    /** The claimed host package must be allowed and one of the packages of the calling uid. */
    static boolean isAllowedHost(String packageName, String[] uidPackages) {
        if (packageName == null || uidPackages == null) {
            return false;
        }
        boolean owned = false;
        for (String pkg : uidPackages) {
            if (packageName.equals(pkg)) {
                owned = true;
                break;
            }
        }
        return owned && isAllowed(new String[] {packageName});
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
