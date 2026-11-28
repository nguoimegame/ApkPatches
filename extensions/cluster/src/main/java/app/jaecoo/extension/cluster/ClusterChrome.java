package app.jaecoo.extension.cluster;

import android.annotation.SuppressLint;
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

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Runs inside a patched map app (Waze, Google Maps). The patch calls {@link #install} and then
 * {@link #setIds} (a fixed list of view id names) at the top of {@code Application.onCreate} (or
 * at the end of {@code Application.<init>}). Whenever an Activity's window sits on a display
 * other than the main one (JaecooApp projects the app onto the instrument cluster, which has no
 * touch), the views with those ids are set to GONE; when the window is back on the main display
 * they get their old visibility back. See docs/design.md.
 *
 * The first time an Activity shows up on a secondary display its view tree is written to
 * logcat once (tag {@code ApkPatches}, lines starting with {@code dump}), to find the ids of
 * views that are not in the list yet.
 *
 * Nothing here may break the app: every entry point catches Throwable and logs it once.
 */
public final class ClusterChrome {

    static final String TAG = "ApkPatches";

    private static volatile boolean installed;
    private static volatile boolean onSecondaryDisplay;
    private static volatile String[] idNames = new String[0];
    private static volatile String[] tagNames = new String[0];
    private static final Set<String> loggedErrors = Collections.synchronizedSet(new HashSet<String>());

    /** Lazily resolved Compose runtime handles (reflection so this extension needs no Compose dep). */
    private static volatile boolean composeInitAttempted;
    private static volatile Object composeSecondaryState;
    private static volatile Method composeStateGet;
    private static volatile Method composeStateSet;
    private static volatile Method composeConsume;
    private static volatile Object composeLocalView;
    private static volatile Object composeSnapshotCompanion;
    private static volatile Method composeSendApply;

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

    /** Per window: what is hidden, the layout listener, scratch buffers, and resolved view ids. */
    private static final class WindowState {
        final HideState<View> hidden = new HideState<>(VIEW_ACCESS);
        final List<View> stack = new ArrayList<>(32);
        final List<View> matched = new ArrayList<>(16);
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
            idNames = parseList(commaSeparated);
            for (WindowState state : windows.values()) {
                state.ids = null;
            }
            Log.i(TAG, "cluster chrome configured, " + idNames.length + " ids");
        } catch (Throwable t) {
            logOnce("setIds", t);
        }
    }

    /** String View tags to hide, comma separated. Used for views added in code without XML resource ids. */
    public static void setTags(String commaSeparated) {
        try {
            tagNames = parseList(commaSeparated);
            Log.i(TAG, "cluster chrome configured, " + tagNames.length + " tags");
        } catch (Throwable t) {
            logOnce("setTags", t);
        }
    }

    private static String[] parseList(String commaSeparated) {
        if (commaSeparated == null || commaSeparated.isEmpty()) {
            return new String[0];
        }
        String[] raw = commaSeparated.split(",");
        List<String> clean = new ArrayList<>(raw.length);
        for (String item : raw) {
            String trimmed = item.trim();
            if (!trimmed.isEmpty()) {
                clean.add(trimmed);
            }
        }
        return clean.toArray(new String[0]);
    }

    /**
     * True while the active Activity window is on a display other than {@link Display#DEFAULT_DISPLAY}.
     */
    public static boolean isOnSecondaryDisplay() {
        return onSecondaryDisplay;
    }

    /**
     * Compose-reactive check for hooks inside {@code @Composable} functions (e.g. Waze's
     * {@code StartStateSheet}). Reads a Compose {@code MutableState<Boolean>} so the enclosing
     * {@code RecomposeScope} automatically recomposes whenever the window moves between displays,
     * and also inspects {@code LocalView.current.getDisplay()} so frame 1 is accurate even before
     * {@code OnGlobalLayoutListener} runs.
     */
    public static boolean isOnSecondaryDisplay(Object composer) {
        try {
            ensureComposeBridge();
            Object state = composeSecondaryState;
            Method get = composeStateGet;
            boolean stateVal = onSecondaryDisplay;
            if (state != null && get != null) {
                Object raw = get.invoke(state);
                if (raw instanceof Boolean) {
                    stateVal = (Boolean) raw;
                }
            }
            if (composer != null && composeConsume != null && composeLocalView != null) {
                Object viewObj = composeConsume.invoke(composer, composeLocalView);
                if (viewObj instanceof View) {
                    Display d = ((View) viewObj).getDisplay();
                    if (d != null) {
                        return d.getDisplayId() != Display.DEFAULT_DISPLAY;
                    }
                }
            }
            return stateVal;
        } catch (Throwable t) {
            logOnce("composeCheck", t);
            return onSecondaryDisplay;
        }
    }

    private static void setSecondaryDisplay(boolean secondary) {
        if (onSecondaryDisplay == secondary) {
            return;
        }
        onSecondaryDisplay = secondary;
        Log.i(TAG, "secondary display=" + secondary);
        try {
            Object state = composeSecondaryState;
            Method set = composeStateSet;
            if (state != null && set != null) {
                set.invoke(state, Boolean.valueOf(secondary));
                if (composeSnapshotCompanion != null && composeSendApply != null) {
                    composeSendApply.invoke(composeSnapshotCompanion);
                }
            }
        } catch (Throwable t) {
            logOnce("composeSet", t);
        }
    }

    private static void ensureComposeBridge() {
        if (composeInitAttempted) {
            return;
        }
        composeInitAttempted = true;
        try {
            Class<?> snapshotStateKt = Class.forName("androidx.compose.runtime.SnapshotStateKt");
            Class<?> policyClass = Class.forName("androidx.compose.runtime.SnapshotMutationPolicy");
            Method mutableStateOf = snapshotStateKt.getMethod(
                    "mutableStateOf$default", Object.class, policyClass, int.class, Object.class);
            Object state = mutableStateOf.invoke(null, Boolean.valueOf(onSecondaryDisplay), null, 2, null);
            Method get = Class.forName("androidx.compose.runtime.State").getMethod("getValue");
            Method set = Class.forName("androidx.compose.runtime.MutableState").getMethod("setValue", Object.class);
            composeStateGet = get;
            composeStateSet = set;
            composeSecondaryState = state;

            try {
                Class<?> locals = Class.forName("androidx.compose.ui.platform.AndroidCompositionLocals_androidKt");
                Object localView = locals.getMethod("getLocalView").invoke(null);
                Class<?> compLocal = Class.forName("androidx.compose.runtime.CompositionLocal");
                Method consume = Class.forName("androidx.compose.runtime.Composer").getMethod("consume", compLocal);
                composeLocalView = localView;
                composeConsume = consume;
            } catch (Throwable t) {
                logOnce("composeLocalView", t);
            }

            try {
                Class<?> snapshotClass = Class.forName("androidx.compose.runtime.snapshots.Snapshot");
                Object companion = snapshotClass.getField("Companion").get(null);
                Method sendApply = companion.getClass().getMethod("sendApplyNotifications");
                composeSnapshotCompanion = companion;
                composeSendApply = sendApply;
            } catch (Throwable ignored) {
                // optional: Compose also flushes snapshots on the next frame
            }
            Log.i(TAG, "compose bridge ready");
        } catch (Throwable t) {
            logOnce("composeInit", t);
        }
    }

    public static void install(Application app) {
        try {
            if (installed || app == null) {
                return;
            }
            installed = true;
            app.registerActivityLifecycleCallbacks(new Callbacks());
            Log.i(TAG, "cluster chrome installed");
        } catch (Throwable t) {
            logOnce("install", t);
        }
    }

    private static final class Callbacks implements Application.ActivityLifecycleCallbacks {
        @Override
        public void onActivityStarted(Activity activity) {
            try {
                attach(activity);
                refresh(activity);
            } catch (Throwable t) {
                logOnce("start", t);
            }
        }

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
            try {
                View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
                setSecondaryDisplay(displayId(activity, decor) != Display.DEFAULT_DISPLAY);
            } catch (Throwable t) {
                logOnce("create", t);
            }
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
        if (state == null) {
            return;
        }
        state.stack.clear();
        state.matched.clear();
        if (activity.getWindow() == null) {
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
        setSecondaryDisplay(secondary);
        if (!secondary) {
            state.hidden.restoreAll();
            return;
        }
        if (!state.dumped && decor.getWidth() > 0 && decor.getHeight() > 0) {
            state.dumped = true;
            dump(activity, decor);
        }
        if (state.ids == null) {
            state.ids = resolveIds(activity);
        }
        collect(decor, state.ids, tagNames, state.stack, state.matched);
        state.hidden.apply(true, state.matched);
        state.matched.clear();
    }

    private static int displayId(Activity activity, View decor) {
        Display display = decor != null ? decor.getDisplay() : null;
        if (display == null) {
            display = activity.getWindowManager().getDefaultDisplay();
        }
        return display != null ? display.getDisplayId() : Display.DEFAULT_DISPLAY;
    }

    /**
     * Resolved non-zero resource ids for {@link #idNames}. A renamed app (Google Maps as
     * app.morphe.android.apps.maps) keeps its resources under the original package, so the package
     * is taken from the app's own resources, not from getPackageName().
     */
    @SuppressLint("DiscouragedApi")
    private static int[] resolveIds(Activity activity) {
        String[] names = idNames;
        Resources res = activity.getResources();
        String pkg = resourcePackage(activity, res);
        int[] temp = new int[names.length];
        int count = 0;
        for (String name : names) {
            int id = res.getIdentifier(name, "id", pkg);
            if (id == 0) {
                Log.i(TAG, "id not in this app: " + name);
            } else {
                temp[count++] = id;
            }
        }
        if (count == temp.length) {
            return temp;
        }
        int[] resolved = new int[count];
        System.arraycopy(temp, 0, resolved, 0, count);
        return resolved;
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

    private static boolean containsId(int[] ids, int viewId) {
        if (viewId == View.NO_ID || viewId == 0) {
            return false;
        }
        for (int id : ids) {
            if (id == viewId) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsTag(String[] tags, Object viewTag) {
        if (tags.length == 0 || !(viewTag instanceof String)) {
            return false;
        }
        for (String tag : tags) {
            if (tag.equals(viewTag)) {
                return true;
            }
        }
        return false;
    }

    private static void collect(View root, int[] ids, String[] tags, List<View> stack, List<View> out) {
        out.clear();
        if (ids.length == 0 && tags.length == 0) {
            return;
        }
        stack.clear();
        stack.add(root);
        while (!stack.isEmpty()) {
            View v = stack.remove(stack.size() - 1);
            if (containsId(ids, v.getId()) || containsTag(tags, v.getTag())) {
                out.add(v);
                continue; // its children go with it
            }
            if (v instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) {
                    stack.add(g.getChildAt(i));
                }
            }
        }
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
        Object tag = v.getTag();
        if (tag instanceof String && !((String) tag).isEmpty()) {
            line.append(" tag=\"").append(tag).append('"');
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
