package app.jaecoo.extension.tiktok;

import android.graphics.Outline;
import android.os.Bundle;
import android.view.View;
import android.view.ViewOutlineProvider;
import java.util.Locale;

/** Language, accent and sizes of the embedded UI, from JaecooApp's host config. The UI itself is always dark. */
final class UiTheme {

    private static final int DEFAULT_ACCENT = 0xFFFE2C55;
    private static final float MIN_SCALE = 0.75f;
    private static final float MAX_SCALE = 2f;

    final int accent;
    /** The panel is in the host's split screen. */
    final boolean inSplit;
    /** The card sits in a row of the host that moves sideways. */
    final boolean rowDrag;
    private final boolean vietnamese;
    private final float unit;
    private final float corner;

    private UiTheme(int accent, boolean vietnamese, float unit, float corner, boolean inSplit,
                    boolean rowDrag) {
        this.accent = accent;
        this.inSplit = inSplit;
        this.rowDrag = rowDrag;
        this.vietnamese = vietnamese;
        this.unit = unit;
        this.corner = corner;
    }

    static UiTheme from(Bundle config, float density) {
        Bundle c = config == null ? Bundle.EMPTY : config;
        String locale = c.getString(EmbedContract.CONFIG_LOCALE, Locale.getDefault().toLanguageTag());
        float corner = c.getFloat(EmbedContract.CONFIG_CORNER, 0f);
        return new UiTheme(c.getInt(EmbedContract.CONFIG_ACCENT, DEFAULT_ACCENT), locale.startsWith("vi"),
            density * clampScale(c.getFloat(EmbedContract.CONFIG_SCALE, 1f)), corner > 0f ? corner : 0f,
            c.getBoolean(EmbedContract.CONFIG_IN_SPLIT, false), c.getBoolean(EmbedContract.CONFIG_ROW_DRAG, false));
    }

    /** The host's scale, kept between 0.75 and 2; missing or broken is 1. */
    static float clampScale(float scale) {
        return scale > 0f ? Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale)) : 1f;
    }

    int dp(float value) {
        return Math.round(value * unit);
    }

    String t(String vi, String en) {
        return vietnamese ? vi : en;
    }

    /** Clips [view] (and the video in it, a TextureView) to the host's round corners. */
    void round(View view) {
        final float radius = corner;
        view.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View v, Outline outline) {
                outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radius);
            }
        });
        view.setClipToOutline(radius > 0f);
        view.invalidateOutline();
    }
}
