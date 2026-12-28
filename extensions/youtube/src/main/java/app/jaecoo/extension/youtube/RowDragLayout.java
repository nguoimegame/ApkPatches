package app.jaecoo.extension.youtube;

import android.content.Context;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * The card's root. The host cannot see touches on our surface, so a sideways swipe is taken from the views in here and
 * told to the host, which moves its card row with it (contract: onRowDrag).
 */
final class RowDragLayout extends FrameLayout {

    interface Listener {
        /** @param phase one of EmbedContract.DRAG_*, which says what value is */
        void onRowDrag(int phase, int value);
    }

    private static final int VELOCITY_UNITS_MS = 1000;

    private final Listener listener;
    private final RowDrag drag;
    private final int maxVelocity;
    private VelocityTracker velocity;
    private int pointer;
    private boolean enabled;
    /** The row had this touch: the views in here do not get the rest of it. */
    private boolean taken;

    RowDragLayout(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        ViewConfiguration config = ViewConfiguration.get(context);
        drag = new RowDrag(config.getScaledTouchSlop());
        maxVelocity = config.getScaledMaximumFlingVelocity();
    }

    /** Whether the host has a row that moves sideways; from the next touch on. */
    void setRowDrag(boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            finish(0);
            taken = false;
            if (enabled) {
                pointer = event.getPointerId(0);
                drag.down(event.getRawX(), event.getRawY());
                velocity = VelocityTracker.obtain();
            }
        }
        if (velocity != null) {
            track(event, action);
        }
        return taken || super.dispatchTouchEvent(event);
    }

    @Override
    protected void onDetachedFromWindow() {
        finish(0);
        super.onDetachedFromWindow();
    }

    private void track(MotionEvent event, int action) {
        MotionEvent onScreen = MotionEvent.obtain(event);
        onScreen.offsetLocation(event.getRawX() - event.getX(), event.getRawY() - event.getY());
        velocity.addMovement(onScreen);
        onScreen.recycle();

        int index = event.findPointerIndex(pointer);
        boolean lifted = action == MotionEvent.ACTION_UP
            || action == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == index;
        if (lifted) {
            velocity.computeCurrentVelocity(VELOCITY_UNITS_MS, maxVelocity);
            finish(Math.round(velocity.getXVelocity(pointer)));
        } else if (action == MotionEvent.ACTION_CANCEL || index < 0) {
            finish(0);
        } else if (action == MotionEvent.ACTION_MOVE) {
            move(event, index);
        }
    }

    private void move(MotionEvent event, int index) {
        // getRawX(int) needs API 29; the first finger gives the same offset to the screen.
        float x = event.getRawX() - event.getX() + event.getX(index);
        float y = event.getRawY() - event.getY() + event.getY(index);
        boolean before = drag.isDragging();
        // A finger going right scrolls towards the start.
        int direction = x > drag.downX() ? -1 : 1;
        boolean appScrolls = !before && scrollsSideways(this, event.getX(index), event.getY(index), direction);
        if (!drag.move(x, y, appScrolls)) {
            return;
        }
        if (!before) {
            taken = true;
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            cancel.recycle();
            listener.onRowDrag(EmbedContract.DRAG_START, 0);
        }
        listener.onRowDrag(EmbedContract.DRAG_MOVE, drag.offset(x));
    }

    /** Whether a view under the finger (the list's tabs) can still scroll that way itself. */
    private static boolean scrollsSideways(ViewGroup parent, float x, float y, int direction) {
        for (int i = parent.getChildCount() - 1; i >= 0; i--) {
            View child = parent.getChildAt(i);
            float inX = x + parent.getScrollX() - child.getX();
            float inY = y + parent.getScrollY() - child.getY();
            if (child.getVisibility() != VISIBLE || inX < 0 || inY < 0 || inX >= child.getWidth()
                || inY >= child.getHeight()) {
                continue;
            }
            if (child.canScrollHorizontally(direction)
                || child instanceof ViewGroup && scrollsSideways((ViewGroup) child, inX, inY, direction)) {
                return true;
            }
        }
        return false;
    }

    /** Ends what is being followed; the row hears of it only when it was moving. */
    private void finish(int speed) {
        if (velocity != null) {
            velocity.recycle();
            velocity = null;
        }
        if (drag.isDragging()) {
            listener.onRowDrag(EmbedContract.DRAG_END, speed);
        }
        drag.end();
    }
}
