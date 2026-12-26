package app.jaecoo.extension.tiktok;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The videos fetched so far and the one shown. Pure state, no Android. */
final class FeedQueue {

    /** Ask for the next page this many videos before the end. */
    private static final int AHEAD = 3;
    /** Videos in a row that do not play before we stop skipping. */
    private static final int MAX_FAILURES = 3;

    private final List<Clip> clips = new ArrayList<>();
    private final Set<String> seen = new HashSet<>();
    private int index;
    private int failures;

    /** Appends the videos not seen before; false when the page brought nothing new. */
    boolean add(List<Clip> page) {
        boolean added = false;
        for (Clip clip : page) {
            if (seen.add(clip.id)) {
                clips.add(clip);
                added = true;
            }
        }
        return added;
    }

    boolean isEmpty() {
        return clips.isEmpty();
    }

    /** Null while empty. */
    Clip current() {
        return at(index);
    }

    /** The video after the current one; null at the end. */
    Clip peekNext() {
        return at(index + 1);
    }

    /** The video before the current one; null at the start. */
    Clip peekPrevious() {
        return at(index - 1);
    }

    /** Moves on; false (nothing changes) at the end. */
    boolean next() {
        if (peekNext() == null) {
            return false;
        }
        index++;
        return true;
    }

    /** Moves back; false (nothing changes) at the start. */
    boolean previous() {
        if (peekPrevious() == null) {
            return false;
        }
        index--;
        return true;
    }

    boolean needsMore() {
        return index + AHEAD >= clips.size();
    }

    /** The current video does not play. True: try another; false: too many in a row, give up. */
    boolean failed() {
        failures++;
        return failures < MAX_FAILURES;
    }

    /** A video plays: the failures before it do not count any more. */
    void played() {
        failures = 0;
    }

    void clear() {
        clips.clear();
        seen.clear();
        index = 0;
        failures = 0;
    }

    private Clip at(int i) {
        return i >= 0 && i < clips.size() ? clips.get(i) : null;
    }
}
