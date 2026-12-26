package app.jaecoo.extension.tiktok;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FocusGateTest {

    private final StringBuilder log = new StringBuilder();
    private boolean grant = true;
    private final FocusGate gate = new FocusGate(new FocusGate.Effects() {
        @Override
        public boolean request() {
            log.append("request ");
            return grant;
        }

        @Override
        public void abandon() {
            log.append("abandon ");
        }

        @Override
        public void pause() {
            log.append("pause ");
        }

        @Override
        public void resume() {
            log.append("resume ");
        }
    });

    private void expect(String effects) {
        assertEquals(effects, log.toString().trim());
        log.setLength(0);
    }

    private void showAndPlay() {
        gate.shown();
        gate.playing(true);
        expect("request");
    }

    @Test
    public void swipingAsksOnlyOnce() {
        showAndPlay();
        for (int i = 0; i < 5; i++) {
            gate.playing(false);
            gate.playing(true);
        }
        expect("");
        gate.hidden();
        expect("abandon");
    }

    @Test
    public void openingWithoutVideoLeavesTheMusicAlone() {
        gate.shown();
        gate.playing(false);
        expect("");
    }

    @Test
    public void nothingIsAskedInTheBackground() {
        gate.playing(true);
        expect("");
        showAndPlay();
        gate.hidden();
        expect("abandon");
        gate.playing(true);
        expect("");
        gate.shown();
        gate.playing(true);
        expect("request");
    }

    @Test
    public void anotherAppTakingOverPausesAndIsNotFoughtBack() {
        showAndPlay();
        gate.lost(false);
        expect("pause");
        // The player list still names our video until the pause gets through.
        gate.playing(true);
        gate.playing(false);
        gate.gained();
        expect("");
    }

    @Test
    public void lossBetweenTwoVideosPausesToo() {
        showAndPlay();
        gate.playing(false);
        gate.lost(false);
        expect("pause");
    }

    @Test
    public void playingAgainAfterALossResumesAndAsks() {
        showAndPlay();
        gate.lost(false);
        gate.playing(false);
        expect("pause");
        gate.playing(true);
        expect("request resume");
    }

    @Test
    public void shortLossResumesOnlyWhatPlayed() {
        showAndPlay();
        gate.lost(true);
        gate.playing(false);
        gate.gained();
        expect("pause resume");
        gate.playing(true);
        expect("");
        gate.playing(false);
        gate.lost(true);
        gate.gained();
        expect("pause");
    }

    @Test
    public void leavingDuringAShortLossForgetsIt() {
        showAndPlay();
        gate.lost(true);
        gate.hidden();
        gate.gained();
        expect("pause abandon");
    }

    @Test
    public void refusedFocusPauses() {
        grant = false;
        gate.shown();
        gate.playing(true);
        expect("request pause");
        gate.playing(false);
        grant = true;
        gate.playing(true);
        expect("request resume");
    }
}
