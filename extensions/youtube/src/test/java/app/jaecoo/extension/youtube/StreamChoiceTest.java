package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class StreamChoiceTest {

    @Test
    public void prefersThirtyFpsAtTheSameHeight() {
        assertEquals(1, StreamChoice.pick(new int[] {720, 720, 480}, new int[] {60, 30, 30}, 720));
    }

    @Test
    public void takesHighFpsWhenNothingElseFits() {
        assertEquals(0, StreamChoice.pick(new int[] {720, 1080}, new int[] {60, 60}, 720));
    }

    @Test
    public void nothingAtOrBelowTheCapGivesMinusOne() {
        assertEquals(-1, StreamChoice.pick(new int[] {1080}, new int[] {30}, 720));
    }

    @Test
    public void tallestUnderTheCapWinsOverLowerThirtyFps() {
        assertEquals(0, StreamChoice.pick(new int[] {720, 480}, new int[] {30, 30}, 720));
    }
}
