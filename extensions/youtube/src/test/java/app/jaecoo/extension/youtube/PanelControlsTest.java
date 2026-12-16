package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PanelControlsTest {

    @Test
    public void controlsStayWhileNothingPlays() {
        assertTrue(PanelControls.visible(false, false, false, 100_000, 0));
        assertTrue(PanelControls.visible(true, false, false, 100_000, 0));
    }

    @Test
    public void controlsHideFourSecondsAfterTheLastTouchWhilePlaying() {
        assertTrue(PanelControls.visible(true, true, false, 13_999, 10_000));
        assertFalse(PanelControls.visible(true, true, false, 14_000, 10_000));
    }

    @Test
    public void draggingTheSeekBarKeepsThem() {
        assertTrue(PanelControls.visible(true, true, true, 100_000, 0));
    }

    @Test
    public void theGridHasAtLeastTwoColumns() {
        assertEquals(2, PanelControls.gridColumns(400, 240));
        assertEquals(4, PanelControls.gridColumns(1000, 240));
        assertEquals(2, PanelControls.gridColumns(0, 0));
    }
}
