package app.jaecoo.extension.cluster;

import android.app.Activity;
import android.app.Application;
import android.content.pm.ApplicationInfo;
import android.content.res.Resources;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Runs inside a patched map app (Waze, Google Maps). The patch calls {@link #setIds} (a fixed list of view id
 * names) and then {@link #install} at the top of {@code Application.onCreate}. Whenever an Activity's
 * window sits on a display other than the main one (JaecooApp projects the app onto the
 * instrument cluster, which has no touch), the views with those ids are set to GONE; when the
 * window is back on the main display they get their old visibility back. See docs/design.md.
 *
 * The first time an Activity shows up on a secondary display its view tree is written to
 * logcat once (tag {@code ApkPatches}, lines starting with {@code dump}), to find the ids of
 * views that are not in the list yet.
 *
 * Nothing here may break the app: every entry point catches Throwable and logs it once.
 */
public final class ClusterChrome {

    static final String TAG = "ApkPatches";

    private static boolean installed;
    private static String[] idNames = new String[0];
    private static final Set<String> loggedErrors = new HashSet<>();

    private static final HideState.Access<View> VIEW_ACCESS = new HideState.Access<View>() {
        @Override
        public int visibility(View view) {
            return view.getVisibility();
        }

        @Override
        public void setVisibility(View view, int visibility) {
            view.setVisibility(visibility);
        }
    };

    /** Per window: what is hidden, the layout listener, whether its tree was dumped. */
    private static final class WindowState {
        final HideState<View> hidden = new HideState<>(VIEW_ACCESS);
        ViewTreeObserver.OnGlobalLayoutListener listener;
        boolean dumped;
        int[] ids;
    }

    private static final WeakHashMap<Activity, WindowState> windows = new WeakHashMap<>();

    private ClusterChrome() {
    }

    /** The view id names to hide, comma separated. Called right after install(), before any Activity resumes. */
    public static void setIds(String commaSeparated) {
        try {
            idNames = commaSeparated == null || commaSeparated.isEmpty()
                    ? new String[0] : commaSeparated.split(",");
        } catch (Throwable t) {
            logOnce("setIds", t);
        }
    }

    public static void install(Application app) {
        try {
            if (installed || app == null) {
                return;
            }
            installed = true;
            app.registerActivityLifecycleCallbacks(new Callbacks());
            Log.i(TAG, "cluster chrome installed, " + idNames.length + " ids");
        } catch (Throwable t) {
            logOnce("install", t);
        }
    }

    private static final class Callbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityResumed(Activity activity) {
            try {
                attach(activity);
                refresh(activity);
            } catch (Throwable t) {
                logOnce("resume", t);
            }
        }

        @Override
        public void onActivityDestroyed(Activity activity) {
            try {
                detach(activity);
            } catch (Throwable t) {
                logOnce("destroy", t);
            }
        }

        @Override
        public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
        }

        @Override
        public void onActivityStarted(Activity activity) {
        }

        @Override
        public void onActivityPaused(Activity activity) {
        }

        @Override
        public void onActivityStopped(Activity activity) {
        }

        @Override
        public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
        }
    }

    private static void attach(final Activity activity) {
        if (windows.containsKey(activity) || activity.getWindow() == null) {
            return;
        }
        final WindowState state = new WindowState();
        state.listener = new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                try {
                    refresh(activity);
                } catch (Throwable t) {
                    logOnce("layout", t);
                }
            }
        };
        windows.put(activity, state);
        activity.getWindow().getDecorView().getViewTreeObserver().addOnGlobalLayoutListener(state.listener);
    }

    private static void detach(Activity activity) {
        WindowState state = windows.remove(activity);
        if (state == null || activity.getWindow() == null) {
            return;
        }
        ViewTreeObserver observer = activity.getWindow().getDecorView().getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnGlobalLayoutListener(state.listener);
        }
    }

    private static void refresh(Activity activity) {
        WindowState state = windows.get(activity);
        if (state == null || activity.getWindow() == null) {
            return;
        }
        View decor = activity.getWindow().getDecorView();
        boolean secondary = displayId(activity, decor) != Display.DEFAULT_DISPLAY;
        if (!secondary) {
            state.hidden.apply(false, new HashMap<String, List<View>>());
            return;
        }
        if (!state.dumped) {
            state.dumped = true;
            dump(activity, decor);
        }
        if (state.ids == null) {
            state.ids = resolveIds(activity);
        }
        state.hidden.apply(true, collect(decor, state.ids));
    }

    private static int displayId(Activity activity, View decor) {
        Display display = decor.getDisplay();
        if (display == null) {
            display = activity.getWindowManager().getDefaultDisplay();
        }
        return display != null ? display.getDisplayId() : Display.DEFAULT_DISPLAY;
    }

    /**
     * Resource ids for {@link #idNames}, 0 for a name this app version does not have. A renamed
     * app (Google Maps as app.morphe.android.apps.maps) keeps its resources under the original
     * package, so the package is taken from the app's own resources, not from getPackageName().
     */
    private static int[] resolveIds(Activity activity) {
        Resources res = activity.getResources();
        String pkg = resourcePackage(activity, res);
        int[] ids = new int[idNames.length];
        for (int i = 0; i < idNames.length; i++) {
            ids[i] = res.getIdentifier(idNames[i], "id", pkg);
            if (ids[i] == 0) {
                Log.i(TAG, "id not in this app: " + idNames[i]);
            }
        }
        return ids;
    }

    private static String resourcePackage(Activity activity, Resources res) {
        ApplicationInfo info = activity.getApplicationInfo();
        int[] candidates = {info.icon, info.labelRes, info.theme};
        for (int id : candidates) {
            if (id != 0) {
                try {
                    return res.getResourcePackageName(id);
                } catch (Resources.NotFoundException ignored) {
                    // try the next one
                }
            }
        }
        return activity.getPackageName();
    }

    private static Map<String, List<View>> collect(View root, int[] ids) {
        Map<Integer, String> wanted = new HashMap<>();
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] != 0) {
                wanted.put(ids[i], idNames[i]);
            }
        }
        Map<String, List<View>> found = new HashMap<>();
        if (wanted.isEmpty()) {
            return found;
        }
        List<View> stack = new ArrayList<>();
        stack.add(root);
        while (!stack.isEmpty()) {
            View v = stack.remove(stack.size() - 1);
            String name = wanted.get(v.getId());
            if (name != null) {
                List<View> list = found.get(name);
                if (list == null) {
                    list = new ArrayList<>();
                    found.put(name, list);
                }
                list.add(v);
                continue; // its children go with it
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    stack.add(g.getChildAt(i));
                }
            }
        }
        return found;
    }

    private static void dump(Activity activity, View root) {
        Log.i(TAG, "dump begin " + activity.getClass().getName());
        dumpView(root, 0);
        Log.i(TAG, "dump end");
    }

    private static void dumpView(View v, int depth) {
        StringBuilder line = new StringBuilder("dump ");
        line.append(depth).append(' ');
        for (int i = 0; i < depth && i < 40; i++) {
            line.append(' ');
        }
        line.append(v.getClass().getName()).append(' ').append(idName(v));
        line.append(' ').append(v.getWidth()).append('x').append(v.getHeight());
        line.append(" vis=").append(v.getVisibility());
        CharSequence desc = v.getContentDescription();
        if (desc != null && desc.length() > 0) {
            line.append(" desc=\"").append(desc).append('"');
        }
        Log.i(TAG, line.toString());
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                dumpView(g.getChildAt(i), depth + 1);
            }
        }
    }

    private static String idName(View v) {
        int id = v.getId();
        if (id == View.NO_ID) {
            return "-";
        }
        try {
            return v.getResources().getResourceEntryName(id);
        } catch (Throwable t) {
            return "#" + Integer.toHexString(id);
        }
    }

    private static void logOnce(String where, Throwable t) {
        try {
            String key = where + ":" + t.getClass().getName();
            if (loggedErrors.add(key)) {
                Log.w(TAG, "cluster chrome failed in " + where, t);
            }
        } catch (Throwable ignored) {
            // never let logging break the app
        }
    }
}
