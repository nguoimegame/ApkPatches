package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RowDragTest {

    private static final int SLOP = 10;

    private final RowDrag drag = new RowDrag(SLOP);

    @Test
    public void aSidewaysSwipeMovesTheRowFromWhereItWasTaken() {
        drag.down(100, 100);
        assertFalse(drag.move(105, 100, false));
        assertTrue(drag.move(120, 104, false));
        assertEquals(0, drag.offset(120));
        assertEquals(-50, drag.offset(70));
    }

    @Test
    public void anUpOrDownSwipeStaysWithTheApp() {
        drag.down(100, 100);
        assertFalse(drag.move(104, 120, false));
        // Turning sideways later does not take it away.
        assertFalse(drag.move(300, 120, false));
    }

    @Test
    public void aDiagonalPastTheSlopIsDecidedAtOnce() {
        drag.down(100, 100);
        // Neither axis is past the slop, the distance is.
        assertTrue(drag.move(109, 106, false));
    }

    @Test
    public void somethingThatScrollsSidewaysItselfKeepsTheSwipe() {
        drag.down(100, 100);
        assertFalse(drag.move(130, 100, true));
        assertFalse(drag.move(200, 100, false));
    }

    @Test
    public void theNextTouchStartsOver() {
        drag.down(100, 100);
        assertTrue(drag.move(130, 100, false));
        drag.end();
        assertFalse(drag.isDragging());
        assertFalse(drag.move(200, 100, false));
        drag.down(100, 100);
        assertTrue(drag.move(70, 100, false));
    }
}
