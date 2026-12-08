package app.jaecoo.extension.youtube;

import android.os.Bundle;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import java.util.Locale;

/** Colours, language and sizes of the embedded UI, from JaecooApp's host config. */
final class UiTheme {

    private static final int DEFAULT_BG = 0xFF1C1C1E;
    private static final int DEFAULT_TEXT = 0xFFFFFFFF;
    private static final int DEFAULT_ACCENT = 0xFFFF3040;

    final boolean night;
    final int background;
    final int text;
    final int secondary;
    final int accent;
    final boolean vietnamese;
    final float density;

    private UiTheme(boolean night, int background, int text, int accent, boolean vietnamese, float density) {
        this.night = night;
        this.background = background;
        this.text = text;
        this.secondary = (text & 0x00FFFFFF) | 0xA0000000;
        this.accent = accent;
        this.vietnamese = vietnamese;
        this.density = density;
    }

    static UiTheme from(Bundle config, float density) {
        Bundle c = config == null ? Bundle.EMPTY : config;
        String locale = c.getString(EmbedContract.CONFIG_LOCALE, Locale.getDefault().toLanguageTag());
        return new UiTheme(
            c.getBoolean(EmbedContract.CONFIG_NIGHT, true),
            c.getInt(EmbedContract.CONFIG_CARD_BG, DEFAULT_BG),
            c.getInt(EmbedContract.CONFIG_TEXT, DEFAULT_TEXT),
            c.getInt(EmbedContract.CONFIG_ACCENT, DEFAULT_ACCENT),
            locale.startsWith("vi"),
            density);
    }

    int dp(float value) {
        return Math.round(value * density);
    }

    String t(String vi, String en) {
        return vietnamese ? vi : en;
    }

    /** Sizes [video] to the largest [w]x[h] box that fits its parent, centred. */
    static void fit(SurfaceView video, int w, int h) {
        if (w <= 0 || h <= 0 || !(video.getParent() instanceof View)) {
            return;
        }
        View parent = (View) video.getParent();
        int pw = parent.getWidth();
        int ph = parent.getHeight();
        if (pw == 0 || ph == 0) {
            return;
        }
        float scale = Math.min(pw / (float) w, ph / (float) h);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) video.getLayoutParams();
        lp.width = Math.round(w * scale);
        lp.height = Math.round(h * scale);
        video.setLayoutParams(lp);
    }
}
