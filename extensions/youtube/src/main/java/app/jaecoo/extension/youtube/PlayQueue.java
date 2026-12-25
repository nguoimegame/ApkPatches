package app.jaecoo.extension.youtube;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * What the next and previous buttons (and the end of a video) play, as in the YouTube app: next is the first
 * suggestion for the current video that was not played yet, previous is the video played before. While a video has no
 * suggestions (still loading, or no network) next takes what is left of the ones before, then goes on in the list the
 * video was tapped in. Pure state, no Android.
 */
final class PlayQueue {

    /** The videos in the order they played; [index] is the current one. */
    private final List<String> played = new ArrayList<>();
    private int index = -1;
    private List<String> suggested = Collections.emptyList();
    private List<String> tapped = Collections.emptyList();
    private int tappedAt;

    /** [list]'s video [at] was tapped: it plays now. A bad index or a null there leaves the queue empty. */
    void set(List<String> list, int at) {
        if (list == null || at < 0 || at >= list.size() || list.get(at) == null) {
            clear();
            return;
        }
        String id = list.get(at);
        if (!id.equals(current())) {
            suggested = Collections.emptyList();
            visit(id);
        }
        tapped = new ArrayList<>(list);
        tappedAt = at;
    }

    /** YouTube's suggestions for [forId]; ignored when another video plays by now, or when there are none. */
    void suggest(String forId, List<String> ids) {
        if (forId != null && forId.equals(current()) && !ids.isEmpty()) {
            suggested = new ArrayList<>(ids);
        }
    }

    void clear() {
        played.clear();
        index = -1;
        suggested = Collections.emptyList();
        tapped = Collections.emptyList();
    }

    String current() {
        return index < 0 ? null : played.get(index);
    }

    boolean hasNext() {
        return index < played.size() - 1 || upNext() != null;
    }

    boolean hasPrevious() {
        return index > 0;
    }

    /** Moves to the next video and returns it, or null (queue unchanged) when there is none. */
    String next() {
        if (index < played.size() - 1) {
            index++;
            return current();
        }
        String id = upNext();
        if (id != null) {
            visit(id);
        }
        return id;
    }

    /** Moves back to the video played before and returns it, or null (queue unchanged) at the first one. */
    String previous() {
        if (!hasPrevious()) {
            return null;
        }
        index--;
        return current();
    }

    /** [id] plays after the current video; the way forward left by {@link #previous} is forgotten. */
    private void visit(String id) {
        played.subList(index + 1, played.size()).clear();
        played.add(id);
        index++;
    }

    private String upNext() {
        if (index < 0) {
            return null;
        }
        String id = firstNew(suggested, 0);
        if (id == null) {
            id = firstNew(tapped, tappedAt + 1);
        }
        return id != null ? id : longestAgo();
    }

    private String firstNew(List<String> ids, int from) {
        for (int i = from; i < ids.size(); i++) {
            String id = ids.get(i);
            if (id != null && !played.contains(id)) {
                return id;
            }
        }
        return null;
    }

    /** Every suggestion was played already: the one played longest ago, so the sound goes on. */
    private String longestAgo() {
        String oldest = null;
        int oldestAt = index;
        for (String id : suggested) {
            int at = played.lastIndexOf(id);
            if (at < oldestAt) {
                oldest = id;
                oldestAt = at;
            }
        }
        return oldest;
    }
}
