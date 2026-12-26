package app.jaecoo.extension.tiktok;

/**
 * When TikTok's own screen holds the audio focus. Asked for when a video starts and kept until TikTok leaves the
 * screen: the car's sound chip mutes for a moment every time it is let go, so not between two videos. Whoever takes it
 * away is not fought: only a video that starts afterwards asks again. Pure state, no Android.
 */
final class FocusGate {

    interface Effects {
        /** False when the system refuses, as during a call. */
        boolean request();

        void abandon();

        /** Stops TikTok's video as if its screen was covered. */
        void pause();

        /** Undoes {@link #pause}. */
        void resume();
    }

    private final Effects effects;
    private boolean visible;
    private boolean playing;
    private boolean held;
    private boolean paused;
    private boolean resumeOnGain;

    FocusGate(Effects effects) {
        this.effects = effects;
    }

    void shown() {
        visible = true;
    }

    void hidden() {
        visible = false;
        playing = false;
        held = false;
        // TikTok's own pause and resume take over from here.
        paused = false;
        resumeOnGain = false;
        effects.abandon();
    }

    /** What the system's list of players says now; may lag behind a pause. */
    void playing(boolean now) {
        if (!visible || now == playing) {
            return;
        }
        playing = now;
        if (!now || held) {
            return;
        }
        resumeOnGain = false;
        held = effects.request();
        if (!held) {
            pause();
        } else if (paused) {
            // The driver started it by hand: the screen must not stay in its paused state.
            paused = false;
            effects.resume();
        }
    }

    void gained() {
        if (!visible) {
            return;
        }
        held = true;
        if (resumeOnGain) {
            resumeOnGain = false;
            paused = false;
            effects.resume();
        }
    }

    /** @param shortly the focus comes back by itself, as after a phone call */
    void lost(boolean shortly) {
        if (!visible) {
            return;
        }
        held = false;
        resumeOnGain = shortly && playing;
        pause();
    }

    private void pause() {
        paused = true;
        effects.pause();
    }
}
