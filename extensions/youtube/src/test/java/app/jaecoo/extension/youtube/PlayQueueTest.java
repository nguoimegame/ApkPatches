package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

public class PlayQueueTest {

    private static PlayQueue tapped(int at, String... ids) {
        PlayQueue q = new PlayQueue();
        q.set(Arrays.asList(ids), at);
        return q;
    }

    @Test
    public void nextIsTheFirstSuggestion() {
        PlayQueue q = tapped(0, "a", "b");
        q.suggest("a", Arrays.asList("s1", "s2"));
        assertTrue(q.hasNext());
        assertEquals("s1", q.next());
        assertEquals("s1", q.current());
    }

    @Test
    public void previousIsTheVideoPlayedBefore() {
        PlayQueue q = tapped(1, "x", "a");
        assertFalse(q.hasPrevious());
        assertNull(q.previous());
        q.suggest("a", Arrays.asList("s1"));
        q.next();
        q.set(Arrays.asList("t"), 0);
        assertEquals("s1", q.previous());
        assertEquals("a", q.previous());
        assertFalse(q.hasPrevious());
        assertNull(q.previous());
        assertEquals("a", q.current());
    }

    @Test
    public void nextAfterPreviousGoesBackForward() {
        PlayQueue q = tapped(0, "a");
        q.suggest("a", Arrays.asList("s1"));
        q.next();
        q.previous();
        q.suggest("a", Arrays.asList("other"));
        assertEquals("s1", q.next());
    }

    @Test
    public void aTapAfterPreviousForgetsTheWayForward() {
        PlayQueue q = tapped(0, "a");
        q.suggest("a", Arrays.asList("s1"));
        q.next();
        q.previous();
        q.set(Arrays.asList("t"), 0);
        assertFalse(q.hasNext());
        assertEquals("a", q.previous());
    }

    @Test
    public void playedVideosAreNotSuggestedAgain() {
        PlayQueue q = tapped(0, "a");
        q.suggest("a", Arrays.asList("s1"));
        q.next();
        q.suggest("s1", Arrays.asList("a", "s1", "s2"));
        assertEquals("s2", q.next());
    }

    @Test
    public void whenEverythingWasPlayedTheOldestOneComesBack() {
        PlayQueue q = tapped(0, "a");
        q.suggest("a", Arrays.asList("s1"));
        q.next();
        q.suggest("s1", Arrays.asList("s2"));
        q.next();
        q.suggest("s2", Arrays.asList("s1", "a", "s2"));
        assertEquals("a", q.next());
        q.suggest("a", Arrays.asList("a"));
        assertFalse(q.hasNext());
    }

    @Test
    public void twoQuickNextsUseTheOldSuggestions() {
        PlayQueue q = tapped(0, "a", "b");
        q.suggest("a", Arrays.asList("s1", "s2"));
        assertEquals("s1", q.next());
        assertEquals("s2", q.next());
        assertEquals("b", q.next());
    }

    @Test
    public void lateSuggestionsOfAnotherVideoAreIgnored() {
        PlayQueue q = tapped(0, "a", "b");
        q.suggest("old", Arrays.asList("s1"));
        assertEquals("b", q.next());
    }

    @Test
    public void aTappedVideoDropsTheSuggestionsOfTheOneBefore() {
        PlayQueue q = tapped(0, "a");
        q.suggest("a", Arrays.asList("s1"));
        q.set(Arrays.asList("t", "u"), 0);
        assertEquals("u", q.next());
    }

    @Test
    public void withoutSuggestionsTheTappedListGoesOn() {
        PlayQueue q = tapped(1, "a", "b", null, "c");
        q.suggest("b", Collections.emptyList());
        assertEquals("c", q.next());
        assertFalse(q.hasNext());
        assertNull(q.next());
        assertEquals("c", q.current());
        assertEquals("b", q.previous());
    }

    @Test
    public void tappingThePlayingVideoAgainKeepsOneStepBack() {
        PlayQueue q = tapped(0, "a");
        q.set(Arrays.asList("b"), 0);
        q.set(Arrays.asList("b"), 0);
        assertEquals("a", q.previous());
    }

    @Test
    public void badInputLeavesItEmpty() {
        PlayQueue q = new PlayQueue();
        q.set(Arrays.asList("a"), 5);
        assertNull(q.current());
        assertFalse(q.hasNext());
        assertFalse(q.hasPrevious());
        q.set(null, 0);
        assertNull(q.current());
        q.set(Arrays.asList("a", null), 1);
        assertNull(q.current());
        q.suggest(null, Arrays.asList("s"));
        assertFalse(q.hasNext());
    }

    @Test
    public void clearForgetsEverything() {
        PlayQueue q = tapped(0, "a", "b");
        q.suggest("a", Arrays.asList("s1"));
        q.clear();
        assertNull(q.current());
        assertNull(q.next());
        assertNull(q.previous());
    }
}
