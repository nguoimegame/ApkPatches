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

    void attached(int surface) {
        set(surface, true);
    }

    void detached(int surface) {
        set(surface, false);
    }

    void panelOpen(boolean open) {
        panelOpen = open;
    }

    void playing(boolean video) {
        hasVideo = video;
    }

    void audioOnly(boolean enabled) {
        audioOnly = enabled;
    }

    boolean isPanelOpen() {
        return panelOpen;
    }

    /** SURFACE_CARD, SURFACE_PANEL, or -1 when no surface may draw the video now. */
    int target() {
        if (panelOpen) {
            return panelAttached ? EmbedContract.SURFACE_PANEL : -1;
        }
        return cardAttached ? EmbedContract.SURFACE_CARD : -1;
    }

    /** A video is loaded but has nowhere to show, no panel is on its way, and audio-only is off. */
    boolean shouldPause() {
        return hasVideo && target() == -1 && !panelOpen && !audioOnly;
    }

    /** The card shows the list (not the player) while the panel is open or nothing is loaded. */
    boolean cardShowsList() {
        return panelOpen || !hasVideo;
    }

    private void set(int surface, boolean value) {
        if (surface == EmbedContract.SURFACE_PANEL) {
            panelAttached = value;
        } else {
            cardAttached = value;
        }
    }
}
