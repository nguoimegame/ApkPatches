package app.jaecoo.extension.youtube;

/** When the panel's title bar and controls show over the video. */
final class PanelControls {

    static final long HIDE_AFTER_MS = 4000;

    private PanelControls() {
    }

    /** Columns of the panel's grid: as many [minCellPx] cells as fit, at least two. */
    static int gridColumns(int widthPx, int minCellPx) {
        return minCellPx > 0 ? Math.max(2, widthPx / minCellPx) : 2;
    }

    static boolean visible(boolean hasVideo, boolean playing, boolean dragging, long now, long lastTouch) {
        return !hasVideo || !playing || dragging || now - lastTouch < HIDE_AFTER_MS;
    }
}
