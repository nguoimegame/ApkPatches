package app.jaecoo.extension.tiktok;

/** The size of a video on a stage: it fills the stage when little is lost, and shows whole otherwise. */
final class StageBox {

    /** The largest part of the video that filling the stage may cut off. */
    private static final float MAX_CUT = 0.25f;

    /** The free part of the stage's width from which the caption goes beside the video instead of over it. */
    private static final float SIDE_PART = 0.55f;

    private StageBox() {}

    /** A video [w] wide leaves room for the caption next to it on a stage [pw] wide. */
    static boolean captionBeside(int pw, int w) {
        return pw > 0 && pw - w >= pw * SIDE_PART;
    }

    /** Width and height of a [w]x[h] video on a [pw]x[ph] stage; the stage's own size while either is unknown. */
    static int[] size(int pw, int ph, int w, int h) {
        if (pw <= 0 || ph <= 0 || w <= 0 || h <= 0) {
            return new int[] {pw, ph};
        }
        float sx = pw / (float) w;
        float sy = ph / (float) h;
        float fill = Math.max(sx, sy);
        float fit = Math.min(sx, sy);
        float scale = 1f - fit / fill <= MAX_CUT ? fill : fit;
        return new int[] {Math.round(w * scale), Math.round(h * scale)};
    }
}
