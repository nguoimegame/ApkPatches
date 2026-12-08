package app.jaecoo.extension.youtube;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentCallbacks;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.Configuration;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Starts with YouTube's process (a provider is created before any activity) and keeps YouTube's
 * screens at hdpi: the application's resources now, each activity's just before it is created, and
 * all of them again after a configuration change resets them. The embedded card and panel are not
 * touched: they use the car display's own context. Any failure is only logged.
 */
public final class DensityProvider extends ContentProvider {

    private final Set<Activity> live = Collections.newSetFromMap(new WeakHashMap<>());
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    public boolean onCreate() {
        try {
            Application app = (Application) getContext().getApplicationContext();
            Density.apply(app.getResources());
            app.registerActivityLifecycleCallbacks(new Callbacks());
            app.registerComponentCallbacks(new ComponentCallbacks() {
                @Override
                public void onConfigurationChanged(Configuration newConfig) {
                    // Runs before the activities get the new configuration: raise them right after.
                    main.post(() -> reapply(app));
                }

                @Override
                public void onLowMemory() {}
            });
            Log.i(Embed.TAG, "hdpi on");
        } catch (Throwable t) {
            Log.w(Embed.TAG, "hdpi failed", t);
        }
        return true;
    }

    private void reapply(Application app) {
        try {
            Density.apply(app.getResources());
            for (Activity activity : live.toArray(new Activity[0])) {
                Density.apply(activity.getResources());
            }
        } catch (Throwable t) {
            Log.w(Embed.TAG, "hdpi reapply failed", t);
        }
    }

    private final class Callbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityPreCreated(Activity activity, Bundle savedInstanceState) {
            try {
                Density.apply(activity.getResources());
                live.add(activity);
            } catch (Throwable t) {
                Log.w(Embed.TAG, "hdpi activity failed", t);
            }
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {}

        @Override
        public void onActivityStarted(Activity activity) {}

        @Override
        public void onActivityResumed(Activity activity) {}

        @Override
        public void onActivityPaused(Activity activity) {}

        @Override
        public void onActivityStopped(Activity activity) {}

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}

        @Override
        public void onActivityDestroyed(Activity activity) {
            live.remove(activity);
        }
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
