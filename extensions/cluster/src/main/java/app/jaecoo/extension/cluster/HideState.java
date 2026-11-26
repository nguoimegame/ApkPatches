package app.jaecoo.extension.cluster;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Which views of one window are hidden, and what they looked like before. Generic over the view
 * type so it can be tested on the JVM; {@link ClusterChrome} uses it with {@code android.view.View}.
 *
 * On a secondary display (the instrument cluster) every listed view is set to GONE. Its
 * visibility before that is remembered (the latest value the app gave it), so moving the window back to the main
 * display returns it exactly as the app left it. A view that is already GONE is never touched,
 * so calling this from a layout listener does not start a layout loop. Views are held weakly:
 * one the app throws away is simply forgotten.
 */
final class HideState<T> {

    static final int GONE = 8;

    interface Access<T> {
        int visibility(T view);

        void setVisibility(T view, int visibility);
    }

    private final Access<T> access;
    private final WeakHashMap<T, Integer> original = new WeakHashMap<>();

    HideState(Access<T> access) {
        this.access = access;
    }

    void apply(boolean onSecondaryDisplay, Map<String, List<T>> viewsById) {
        if (onSecondaryDisplay) {
            for (List<T> list : viewsById.values()) {
                for (T view : list) {
                    hide(view);
                }
            }
        } else {
            restoreAll();
        }
    }

    void apply(boolean onSecondaryDisplay, Iterable<T> views) {
        if (onSecondaryDisplay) {
            for (T view : views) {
                hide(view);
            }
        } else {
            restoreAll();
        }
    }

    private void hide(T view) {
        int now = access.visibility(view);
        if (now != GONE) {
            // The app (re)set this view since we last looked, so that is what it wants to see
            // when the window is back on the main display; also covers the first time.
            original.put(view, now);
            access.setVisibility(view, GONE);
        } else if (!original.containsKey(view)) {
            original.put(view, GONE);
        }
    }

    void restoreAll() {
        if (original.isEmpty()) {
            return;
        }
        List<Map.Entry<T, Integer>> entries = new ArrayList<>(original.entrySet());
        original.clear();
        for (Map.Entry<T, Integer> e : entries) {
            T view = e.getKey();
            int before = e.getValue();
            if (view != null && access.visibility(view) != before) {
                access.setVisibility(view, before);
            }
        }
    }
}
