package app.jaecoo.extension.tiktok;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.Test;

public class FeedQueueTest {

    private static List<Clip> page(String... ids) {
        List<Clip> out = new ArrayList<>();
        for (String id : ids) {
            out.add(new Clip(id, "a", "t", "", Collections.singletonList("https://x/" + id), 9, 16));
        }
        return out;
    }

    @Test
    public void repeatedVideosAreAddedOnce() {
        FeedQueue q = new FeedQueue();
        assertTrue(q.add(page("1", "2", "1")));
        assertFalse(q.add(page("2", "1")));
        assertTrue(q.next());
        assertEquals("2", q.current().id);
        assertNull(q.peekNext());
    }

    @Test
    public void theEndsKeepTheVideo() {
        FeedQueue q = new FeedQueue();
        q.add(page("1"));
        assertFalse(q.next());
        assertFalse(q.previous());
        assertEquals("1", q.current().id);
        q.add(page("2"));
        assertTrue(q.next());
        assertTrue(q.previous());
        assertEquals("1", q.current().id);
    }

    @Test
    public void anEmptyQueueHasNoVideoAndNeedsMore() {
        FeedQueue q = new FeedQueue();
        assertNull(q.current());
        assertFalse(q.next());
        assertTrue(q.needsMore());
    }

    @Test
    public void moreIsNeededThreeVideosBeforeTheEnd() {
        FeedQueue q = new FeedQueue();
        q.add(page("1", "2", "3", "4", "5"));
        assertFalse(q.needsMore());
        q.next();
        assertFalse(q.needsMore());
        q.next();
        assertTrue(q.needsMore());
    }

    @Test
    public void threeFailuresInARowGiveUp() {
        FeedQueue q = new FeedQueue();
        assertTrue(q.failed());
        assertTrue(q.failed());
        assertFalse(q.failed());
    }

    @Test
    public void aVideoThatPlaysClearsTheFailures() {
        FeedQueue q = new FeedQueue();
        q.failed();
        q.failed();
        q.played();
        assertTrue(q.failed());
    }

    @Test
    public void clearForgetsWhatWasSeen() {
        FeedQueue q = new FeedQueue();
        q.add(page("1", "2"));
        q.next();
        q.clear();
        assertTrue(q.isEmpty());
        assertTrue(q.add(page("1")));
        assertEquals("1", q.current().id);
    }
}
