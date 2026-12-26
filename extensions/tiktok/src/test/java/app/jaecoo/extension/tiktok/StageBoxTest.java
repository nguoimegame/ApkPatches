package app.jaecoo.extension.tiktok;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StageBoxTest {

    @Test
    public void aNearShapeFillsTheStage() {
        // 9:16 on 3:4 cuts exactly a quarter.
        assertArrayEquals(new int[] {300, 533}, StageBox.size(300, 400, 720, 1280));
    }

    @Test
    public void aWideStageShowsThePortraitVideoWhole() {
        assertArrayEquals(new int[] {450, 800}, StageBox.size(1200, 800, 720, 1280));
    }

    @Test
    public void aLandscapeVideoOnAPortraitStageShowsWhole() {
        assertArrayEquals(new int[] {300, 169}, StageBox.size(300, 400, 1280, 720));
    }

    @Test
    public void theCaptionGoesBesideANarrowVideoOnly() {
        assertTrue(StageBox.captionBeside(620, 191));
        assertFalse(StageBox.captionBeside(620, 620));
        assertFalse(StageBox.captionBeside(0, 0));
    }

    @Test
    public void anUnknownVideoSizeTakesTheStage() {
        assertArrayEquals(new int[] {300, 400}, StageBox.size(300, 400, 0, 0));
    }
}
