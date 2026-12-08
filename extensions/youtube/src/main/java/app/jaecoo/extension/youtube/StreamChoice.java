package app.jaecoo.extension.youtube;

/** Picks the video stream to play: the tallest at or below a cap, at 30 fps or less when it can. */
final class StreamChoice {

    private static final int SMOOTH_FPS = 30;

    private StreamChoice() {}

    /** Index into [heights]/[fps] (same length), or -1 when no stream is at or below [maxHeight]. */
    static int pick(int[] heights, int[] fps, int maxHeight) {
        int best = -1;
        for (int i = 0; i < heights.length; i++) {
            if (heights[i] > maxHeight) {
                continue;
            }
            if (best < 0 || better(heights[i], fps[i], heights[best], fps[best])) {
                best = i;
            }
        }
        return best;
    }

    private static boolean better(int height, int fps, int bestHeight, int bestFps) {
        if (height != bestHeight) {
            return height > bestHeight;
        }
        return fps <= SMOOTH_FPS && bestFps > SMOOTH_FPS;
    }
}
