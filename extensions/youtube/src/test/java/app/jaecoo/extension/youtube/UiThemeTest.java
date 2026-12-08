package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class UiThemeTest {

    @Test
    public void scaleFromTheHostIsKeptInRange() {
        assertEquals(1.25f, UiTheme.clampScale(1.25f), 0f);
        assertEquals(0.75f, UiTheme.clampScale(0.5f), 0f);
        assertEquals(2f, UiTheme.clampScale(3f), 0f);
    }

    @Test
    public void missingOrBrokenScaleIsOne() {
        assertEquals(1f, UiTheme.clampScale(0f), 0f);
        assertEquals(1f, UiTheme.clampScale(-1f), 0f);
        assertEquals(1f, UiTheme.clampScale(Float.NaN), 0f);
    }

    @Test
    public void fitKeepsTheWholeVideoInside() {
        assertArrayEquals(new int[] {400, 225}, UiTheme.box(1000, 225, 1280, 720, false));
    }

    @Test
    public void coverFillsTheCardAndCutsTheRest() {
        // A wide card 556x228 and a 16:9 video: the width fills, top and bottom are cut.
        assertArrayEquals(new int[] {556, 313}, UiTheme.box(556, 228, 1280, 720, true));
    }

    @Test
    public void theHostCornerIsKeptAndNeverNegative() {
        assertEquals(24f, UiTheme.clampCorner(24f), 0f);
        assertEquals(0f, UiTheme.clampCorner(-3f), 0f);
        assertEquals(0f, UiTheme.clampCorner(Float.NaN), 0f);
    }
}
