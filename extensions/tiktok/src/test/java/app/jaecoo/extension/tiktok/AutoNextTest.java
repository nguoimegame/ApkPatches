package app.jaecoo.extension.tiktok;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AutoNextTest {

    @Test
    public void movesOnWhenThereIsANextVideoAndNoFingerOnTheStage() {
        assertTrue(AutoNext.moves(true, true, false));
    }

    @Test
    public void repeatsAtTheEndOfTheQueue() {
        assertFalse(AutoNext.moves(true, false, false));
    }

    @Test
    public void repeatsWhileTheStageIsMoving() {
        assertFalse(AutoNext.moves(true, true, true));
    }

    @Test
    public void repeatsWhenTurnedOffJustAsTheVideoEnded() {
        assertFalse(AutoNext.moves(false, true, false));
    }
}
