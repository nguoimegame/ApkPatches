package app.jaecoo.extension.youtube;

/**
 * Which surface draws the one video: the panel while it is open (once attached), the card
 * otherwise. Pure state, no Android: the service feeds it events and applies {@link #target()}.
 */
final class VideoRoute {

    private boolean cardAttached;
    private boolean panelAttached;
    private boolean panelOpen;
    private boolean hasVideo;
    private boolean audioOnly;
    private boolean browsing;
    private boolean hostPaused;

    void attached(int surface) {
        set(surface, true);
    }

    void detached(int surface) {
        set(surface, false);
    }

    void panelOpen(boolean open) {
        panelOpen = open;
        browsing = false;
    }

    /** The card shows its list over a video that goes on playing (sound only). */
    void browse(boolean open) {
        browsing = open && hasVideo && !panelOpen;
    }

    boolean cardNowPlaying() {
        return browsing;
    }

    void playing(boolean video) {
        hasVideo = video;
        browsing = browsing && video;
    }

    void audioOnly(boolean enabled) {
        audioOnly = enabled;
    }

    /** JaecooApp paused the video (it left the screen); false once it shows YouTube or plays again. */
    void hostPaused(boolean paused) {
        hostPaused = paused;
    }

    /** The steering wheel may drive the video: it is loaded, on a screen or playing in the background. */
    boolean mediaKeys() {
        return hasVideo && !shouldPause() && (!hostPaused || audioOnly);
    }

    boolean isPanelOpen() {
        return panelOpen;
    }

    /** SURFACE_CARD, SURFACE_PANEL, or -1 when no surface may draw the video now. */
    int target() {
        if (panelOpen) {
            return panelAttached ? EmbedContract.SURFACE_PANEL : -1;
        }
        return cardAttached && !browsing ? EmbedContract.SURFACE_CARD : -1;
    }

    /** A video is loaded but has nowhere to show, no panel is on its way, and audio-only is off. */
    boolean shouldPause() {
        return hasVideo && target() == -1 && !panelOpen && !audioOnly && !(browsing && cardAttached);
    }

    /** The card shows the list (not the player) while the panel is open, nothing is loaded or it is browsing. */
    boolean cardShowsList() {
        return panelOpen || !hasVideo || browsing;
    }

    private void set(int surface, boolean value) {
        if (surface == EmbedContract.SURFACE_PANEL) {
            panelAttached = value;
        } else {
            cardAttached = value;
        }
    }
}
