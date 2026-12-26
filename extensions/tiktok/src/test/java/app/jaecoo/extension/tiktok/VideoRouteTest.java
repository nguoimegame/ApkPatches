package app.jaecoo.extension.tiktok;

import static app.jaecoo.extension.tiktok.EmbedContract.SURFACE_CARD;
import static app.jaecoo.extension.tiktok.EmbedContract.SURFACE_PANEL;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoRouteTest {

    private static VideoRoute onCard() {
        VideoRoute r = new VideoRoute();
        r.attached(SURFACE_CARD, true);
        return r;
    }

    @Test
    public void theCardDrawsWhileThePanelIsClosed() {
        assertEquals(SURFACE_CARD, onCard().target());
        assertFalse(onCard().shouldPause());
    }

    @Test
    public void anOpenPanelWaitsForItsSurfaceWithoutPausing() {
        VideoRoute r = onCard();
        r.panelOpen(true);
        assertEquals(-1, r.target());
        assertFalse(r.shouldPause());
        r.attached(SURFACE_PANEL, true);
        assertEquals(SURFACE_PANEL, r.target());
    }

    @Test
    public void closingThePanelGoesBackToTheCard() {
        VideoRoute r = onCard();
        r.panelOpen(true);
        r.attached(SURFACE_PANEL, true);
        r.panelOpen(false);
        assertEquals(SURFACE_CARD, r.target());
    }

    @Test
    public void aCardThatLeavesTheScreenPauses() {
        VideoRoute r = onCard();
        r.attached(SURFACE_CARD, false);
        assertTrue(r.shouldPause());
    }

    @Test
    public void keysDriveOnlyAVideoOnScreen() {
        VideoRoute r = onCard();
        assertTrue(r.mediaKeys(true));
        assertFalse(r.mediaKeys(false));
        r.hostPaused(true);
        assertFalse(r.mediaKeys(true));
    }
}
