package app.jaecoo.extension.youtube;

import android.content.Context;
import android.os.Binder;
import android.util.Log;

/** Lets only JaecooApp use the embed service. Any failure means "not allowed". */
final class CallerGate {

    private CallerGate() {}

    /** True when one of the caller uid's packages is exactly {@link EmbedContract#HOST_PACKAGE}. */
    static boolean isAllowed(String[] packagesForUid) {
        if (packagesForUid == null) {
            return false;
        }
        for (String name : packagesForUid) {
            if (EmbedContract.HOST_PACKAGE.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** True when the current Binder caller is JaecooApp. */
    static boolean allowed(Context context) {
        try {
            int uid = Binder.getCallingUid();
            boolean ok = isAllowed(context.getPackageManager().getPackagesForUid(uid));
            if (!ok) {
                Log.w(Embed.TAG, "embed caller refused uid=" + uid);
            }
            return ok;
        } catch (Throwable t) {
            Log.w(Embed.TAG, "caller check failed", t);
            return false;
        }
    }
}
