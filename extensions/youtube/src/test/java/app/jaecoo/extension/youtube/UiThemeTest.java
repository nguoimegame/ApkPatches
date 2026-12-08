package app.jaecoo.extension.youtube;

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
}
