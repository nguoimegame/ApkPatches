package app.jaecoo.extension.youtube;

import java.util.ArrayList;
import java.util.List;

/**
 * The videos the next and previous buttons (and the end of a video) walk through: the list the card
 * showed when a video was tapped, frozen at that moment. Pure state, no Android.
 */
final class PlayQueue {

    private final List<String> ids = new ArrayList<>();
    private int index = -1;

    /** Plays [list] from [at]; nulls are dropped, a bad index leaves the queue empty. */
    void set(List<String> list, int at) {
        ids.clear();
        index = -1;
        if (list == null || at < 0 || at >= list.size() || list.get(at) == null) {
            return;
        }
        for (int i = 0; i < list.size(); i++) {
            String id = list.get(i);
            if (id == null) {
                continue;
            }
            if (i == at) {
                index = ids.size();
            }
            ids.add(id);
        }
    }

    void clear() {
        ids.clear();
        index = -1;
    }

    String current() {
        return index < 0 ? null : ids.get(index);
    }

    boolean hasNext() {
        return index >= 0 && index < ids.size() - 1;
    }

    boolean hasPrevious() {
        return index > 0;
    }

    /** Moves to the next video and returns it, or null (queue unchanged) at the end. */
    String next() {
        if (!hasNext()) {
            return null;
        }
        index++;
        return ids.get(index);
    }

    /** Moves to the previous video and returns it, or null (queue unchanged) at the start. */
    String previous() {
        if (!hasPrevious()) {
            return null;
        }
        index--;
        return ids.get(index);
    }
}
