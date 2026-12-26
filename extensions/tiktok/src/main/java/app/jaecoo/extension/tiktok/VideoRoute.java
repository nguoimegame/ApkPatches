package app.jaecoo.extension.tiktok;

/**
 * Which surface draws the one video: the panel while it is open (once attached), the card otherwise. Pure state, no
 * Android: the service feeds it events and applies {@link #target()}.
 */
final class VideoRoute {

    private boolean cardAttached;
    private boolean panelAttached;
    private boolean panelOpen;
    private boolean hostPaused;

    void attached(int surface, boolean value) {
        if (surface == EmbedContract.SURFACE_PANEL) {
            panelAttached = value;
        } else {
            cardAttached = value;
        }
    }

    void panelOpen(boolean open) {
        panelOpen = open;
    }

    boolean isPanelOpen() {
        return panelOpen;
    }

    /** JaecooApp paused the video (it left the screen); false once it plays again or is shown again. */
    void hostPaused(boolean paused) {
        hostPaused = paused;
    }

    /** SURFACE_CARD, SURFACE_PANEL, or -1 when no surface may draw the video now. */
    int target() {
        if (panelOpen) {
            return panelAttached ? EmbedContract.SURFACE_PANEL : -1;
        }
        return cardAttached ? EmbedContract.SURFACE_CARD : -1;
    }

    /** The video has nowhere to show and no panel is on its way. */
    boolean shouldPause() {
        return target() == -1 && !panelOpen;
    }

    /** The steering wheel may drive the video [loaded]. */
    boolean mediaKeys(boolean loaded) {
        return loaded && target() != -1 && !hostPaused;
    }
}
