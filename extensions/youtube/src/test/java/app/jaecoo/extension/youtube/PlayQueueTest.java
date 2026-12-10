package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import org.junit.Test;

public class PlayQueueTest {

    @Test
    public void walksForwardAndBackFromTheTappedVideo() {
        PlayQueue q = new PlayQueue();
        q.set(Arrays.asList("a", "b", "c"), 1);
        assertEquals("b", q.current());
        assertTrue(q.hasPrevious());
        assertTrue(q.hasNext());
        assertEquals("c", q.next());
        assertFalse(q.hasNext());
        assertNull(q.next());
        assertEquals("c", q.current());
        assertEquals("b", q.previous());
        assertEquals("a", q.previous());
        assertFalse(q.hasPrevious());
        assertNull(q.previous());
        assertEquals("a", q.current());
    }

    @Test
    public void nullIdsAreSkippedAndTheIndexFollows() {
        PlayQueue q = new PlayQueue();
        q.set(Arrays.asList(null, "a", null, "b"), 3);
        assertEquals("b", q.current());
        assertEquals("a", q.previous());
        assertFalse(q.hasPrevious());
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
    }

    @Test
    public void clearForgetsEverything() {
        PlayQueue q = new PlayQueue();
        q.set(Arrays.asList("a", "b"), 0);
        q.clear();
        assertNull(q.current());
        assertNull(q.next());
    }
}
