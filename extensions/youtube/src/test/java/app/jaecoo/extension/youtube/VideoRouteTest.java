package app.jaecoo.extension.youtube;

import static app.jaecoo.extension.youtube.EmbedContract.SURFACE_CARD;
import static app.jaecoo.extension.youtube.EmbedContract.SURFACE_PANEL;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VideoRouteTest {

    private static VideoRoute playingInCard() {
        VideoRoute route = new VideoRoute();
        route.attached(SURFACE_CARD);
        route.playing(true);
        return route;
    }

    @Test
    public void playingWithPanelClosedDrawsInTheCard() {
        VideoRoute route = playingInCard();
        assertEquals(SURFACE_CARD, route.target());
        assertFalse(route.cardShowsList());
        assertFalse(route.shouldPause());
    }

    @Test
    public void openingThePanelBeforeItIsAttachedWaitsWithoutPausing() {
        VideoRoute route = playingInCard();
        route.panelOpen(true);
        assertEquals(-1, route.target());
        assertTrue(route.cardShowsList());
        assertFalse(route.shouldPause());
        route.attached(SURFACE_PANEL);
        assertEquals(SURFACE_PANEL, route.target());
    }

    @Test
    public void cardLeavingWhilePanelOpenKeepsThePanel() {
        VideoRoute route = playingInCard();
        route.panelOpen(true);
        route.attached(SURFACE_PANEL);
        route.detached(SURFACE_CARD);
        assertEquals(SURFACE_PANEL, route.target());
        assertFalse(route.shouldPause());
    }

    @Test
    public void closingThePanelWithTheCardGonePauses() {
        VideoRoute route = playingInCard();
        route.panelOpen(true);
        route.attached(SURFACE_PANEL);
        route.detached(SURFACE_CARD);
        route.panelOpen(false);
        route.detached(SURFACE_PANEL);
        assertEquals(-1, route.target());
        assertTrue(route.shouldPause());
    }

    @Test
    public void collapsingBringsTheVideoBackToTheCard() {
        VideoRoute route = playingInCard();
        route.panelOpen(true);
        route.attached(SURFACE_PANEL);
        route.panelOpen(false);
        assertEquals(SURFACE_CARD, route.target());
        assertFalse(route.cardShowsList());
    }

    @Test
    public void noVideoShowsTheListAndNeverPauses() {
        VideoRoute route = playingInCard();
        route.playing(false);
        assertTrue(route.cardShowsList());
        route.detached(SURFACE_CARD);
        assertFalse(route.shouldPause());
    }

    @Test
    public void audioOnlyKeepsPlayingWhenNoSurfaceAttached() {
        VideoRoute route = playingInCard();
        route.audioOnly(true);
        route.detached(SURFACE_CARD);
        assertEquals(-1, route.target());
        assertFalse(route.shouldPause());
    }

    @Test
    public void disablingAudioOnlyWithNoSurfacePauses() {
        VideoRoute route = playingInCard();
        route.audioOnly(true);
        route.detached(SURFACE_CARD);
        route.audioOnly(false);
        assertEquals(-1, route.target());
        assertTrue(route.shouldPause());
    }

    @Test
    public void attachingPanelWhileAudioOnlyRoutesVideoToPanel() {
        VideoRoute route = playingInCard();
        route.audioOnly(true);
        route.detached(SURFACE_CARD);
        route.panelOpen(true);
        route.attached(SURFACE_PANEL);
        assertEquals(SURFACE_PANEL, route.target());
        assertFalse(route.shouldPause());
    }

    @Test
    public void browsingOnTheCardShowsTheListAndKeepsTheSound() {
        VideoRoute route = playingInCard();
        route.browse(true);
        assertEquals(-1, route.target());
        assertTrue(route.cardShowsList());
        assertTrue(route.cardNowPlaying());
        assertFalse(route.shouldPause());
        route.browse(false);
        assertEquals(SURFACE_CARD, route.target());
        assertFalse(route.cardNowPlaying());
    }

    @Test
    public void browsingCardLeavingTheScreenPauses() {
        VideoRoute route = playingInCard();
        route.browse(true);
        route.detached(SURFACE_CARD);
        assertTrue(route.shouldPause());
    }

    @Test
    public void browsingEndsWithTheVideoOrThePanel() {
        VideoRoute route = playingInCard();
        route.browse(true);
        route.playing(false);
        route.playing(true);
        assertFalse(route.cardShowsList());
        route.browse(true);
        route.panelOpen(true);
        assertFalse(route.cardNowPlaying());
        route.panelOpen(false);
        assertFalse(route.cardShowsList());
    }

    @Test
    public void mediaKeysWorkOnlyWithAVideoOnAScreenOrPlayingInTheBackground() {
        VideoRoute route = new VideoRoute();
        assertFalse(route.mediaKeys());
        route = playingInCard();
        assertTrue(route.mediaKeys());
        route.detached(SURFACE_CARD);
        assertFalse(route.mediaKeys());
        route.audioOnly(true);
        assertTrue(route.mediaKeys());
    }

    @Test
    public void mediaKeysStayOffAfterTheHostPausesUntilItShowsYouTubeAgain() {
        VideoRoute route = playingInCard();
        route.hostPaused(true);
        assertFalse(route.mediaKeys());
        route.hostPaused(false);
        assertTrue(route.mediaKeys());
        route.hostPaused(true);
        route.audioOnly(true);
        assertTrue(route.mediaKeys());
    }
}
