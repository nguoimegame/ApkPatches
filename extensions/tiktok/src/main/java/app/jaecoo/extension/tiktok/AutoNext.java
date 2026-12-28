package app.jaecoo.extension.tiktok;

/** What follows a video that ended. Pure logic. */
final class AutoNext {

    /**
     * True: slide on to the next video. False: play this one again (auto scroll was just turned off, the end of the
     * queue, or the stage is moving under a finger).
     */
    static boolean moves(boolean autoNext, boolean hasNext, boolean stageBusy) {
        return autoNext && hasNext && !stageBusy;
    }

    private AutoNext() {
    }
}
