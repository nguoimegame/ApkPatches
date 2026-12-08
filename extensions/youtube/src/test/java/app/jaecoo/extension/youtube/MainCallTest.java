package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class MainCallTest {

    @Test
    public void aCallTheMainThreadRunsInTimeReturnsItsResult() throws Exception {
        assertEquals("ok", MainCall.await(Runnable::run, () -> "ok", 1000));
    }

    @Test
    public void aCallThatTimesOutIsCancelledAndNeverRunsLater() throws Exception {
        List<Runnable> queued = new ArrayList<>();
        AtomicBoolean ran = new AtomicBoolean();
        assertNull(MainCall.await(queued::add, () -> {
            ran.set(true);
            return "late";
        }, 10));
        queued.get(0).run();
        assertFalse(ran.get());
    }
}
