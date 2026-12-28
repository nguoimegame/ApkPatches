package app.jaecoo.extension.youtube;

/**
 * Tells a sideways swipe, which moves JLauncher's card row, from what the app does with the touch itself. Decided once
 * per touch, as soon as the finger is past the slop. Screen coordinates: the card moves under the finger.
 */
final class RowDrag {

    private enum Phase { IDLE, UNDECIDED, DRAGGING, APP }

    private final int slop;
    private Phase phase = Phase.IDLE;
    private float downX;
    private float downY;
    private float takenX;

    RowDrag(int slop) {
        this.slop = slop;
    }

    void down(float x, float y) {
        phase = Phase.UNDECIDED;
        downX = x;
        downY = y;
    }

    /**
     * @param appScrolls something under the finger scrolls sideways itself in this direction
     * @return whether the touch moves the row
     */
    boolean move(float x, float y, boolean appScrolls) {
        if (phase == Phase.UNDECIDED) {
            float dx = x - downX;
            float dy = y - downY;
            if (dx * dx + dy * dy > (float) slop * slop) {
                phase = Math.abs(dx) > Math.abs(dy) && !appScrolls ? Phase.DRAGGING : Phase.APP;
                takenX = x;
            }
        }
        return isDragging();
    }

    boolean isDragging() {
        return phase == Phase.DRAGGING;
    }

    float downX() {
        return downX;
    }

    /** How far the finger went since the row took the touch. */
    int offset(float x) {
        return Math.round(x - takenX);
    }

    void end() {
        phase = Phase.IDLE;
    }
}
