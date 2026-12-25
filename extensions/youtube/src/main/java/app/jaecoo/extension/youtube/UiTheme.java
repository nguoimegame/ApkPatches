package app.jaecoo.extension.youtube;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.graphics.Outline;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.FrameLayout;
import android.widget.ImageView;
import java.util.List;
import java.util.Locale;

/** Colours, language and sizes of the embedded UI, from JaecooApp's host config. */
final class UiTheme {

    private static final int DEFAULT_BG = 0xFF1C1C1E;
    private static final int DEFAULT_TEXT = 0xFFFFFFFF;
    private static final int DEFAULT_ACCENT = 0xFFFF3040;
    private static final float MIN_SCALE = 0.75f;
    private static final float MAX_SCALE = 2f;

    final boolean night;
    final int background;
    final int text;
    final int secondary;
    final int accent;
    final boolean vietnamese;
    final float density;
    /** The host's text size over ours: every size of the embedded UI is multiplied by it. */
    final float scale;
    /** The host's corner radius in px: the embedded UI rounds its corners to match the card. */
    final float corner;
    /** The host's buttons for the card and the panel (HostButtons ids); null: the host sent none. */
    final List<String> cardButtons;
    final List<String> panelButtons;

    private UiTheme(boolean night, int background, int text, int accent, boolean vietnamese, float density, float scale,
                    float corner, List<String> cardButtons, List<String> panelButtons) {
        this.night = night;
        this.background = background;
        this.text = text;
        this.secondary = (text & 0x00FFFFFF) | 0xA0000000;
        this.accent = accent;
        this.vietnamese = vietnamese;
        this.density = density;
        this.scale = scale;
        this.corner = corner;
        this.cardButtons = cardButtons;
        this.panelButtons = panelButtons;
    }

    static UiTheme from(Bundle config, float density) {
        Bundle c = config == null ? Bundle.EMPTY : config;
        String locale = languageTag(c);
        return new UiTheme(
            c.getBoolean(EmbedContract.CONFIG_NIGHT, true),
            c.getInt(EmbedContract.CONFIG_CARD_BG, DEFAULT_BG),
            c.getInt(EmbedContract.CONFIG_TEXT, DEFAULT_TEXT),
            c.getInt(EmbedContract.CONFIG_ACCENT, DEFAULT_ACCENT),
            locale.startsWith("vi"),
            density,
            clampScale(c.getFloat(EmbedContract.CONFIG_SCALE, 1f)),
            clampCorner(c.getFloat(EmbedContract.CONFIG_CORNER, 0f)),
            HostButtons.read(c, EmbedContract.CONFIG_CARD_BUTTONS),
            HostButtons.read(c, EmbedContract.CONFIG_PANEL_BUTTONS));
    }

    /** The host's language (BCP 47), or the system's when it sends none. */
    static String languageTag(Bundle config) {
        String system = Locale.getDefault().toLanguageTag();
        return config == null ? system : config.getString(EmbedContract.CONFIG_LOCALE, system);
    }

    /** The same sizes and accent, white on near black: the panel stays dark whatever the host's theme. */
    UiTheme onBlack() {
        return new UiTheme(true, 0xFF101012, DEFAULT_TEXT, accent, vietnamese, density, scale, corner, cardButtons,
            panelButtons);
    }

    int dp(float value) {
        return Math.round(value * density * scale);
    }

    /** A text size in pixels, for setTextSize(COMPLEX_UNIT_PX, ...). */
    float sp(float value) {
        return value * density * scale;
    }

    /** The host's scale, kept between 0.75 and 2; missing or broken is 1. */
    static float clampScale(float scale) {
        if (!(scale > 0f)) {
            return 1f;
        }
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
    }

    /**
     * A round icon button [sizeDp] across, the icon in [color], on [bg] (0: no background). Its
     * content description is [label].
     */
    ImageView icon(Context context, Glyph.Kind kind, int color, int bg, float sizeDp, String label) {
        ImageView b = new ImageView(context);
        b.setImageDrawable(new Glyph(kind, color));
        int pad = dp(sizeDp * 0.22f);
        b.setPadding(pad, pad, pad, pad);
        if (bg != 0) {
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(bg);
            b.setBackground(circle);
        }
        b.setContentDescription(label);
        b.setLayoutParams(new FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp)));
        return b;
    }

    /** The host's corner radius; missing, broken or negative is 0 (square). */
    static float clampCorner(float corner) {
        return corner > 0f ? corner : 0f;
    }

    /** Clips [view] (and the video in it, a TextureView) to this theme's round corners. */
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

    String t(String vi, String en) {
        return vietnamese ? vi : en;
    }

    /**
     * The size of a [w]x[h] video in a [pw]x[ph] parent: the largest box that fits whole, or with
     * [cover] the smallest that fills it (centred; the parent cuts what sticks out).
     */
    static int[] box(int pw, int ph, int w, int h, boolean cover) {
        float sx = pw / (float) w;
        float sy = ph / (float) h;
        float scale = cover ? Math.max(sx, sy) : Math.min(sx, sy);
        return new int[] {Math.round(w * scale), Math.round(h * scale)};
    }

    /** Sizes [video] to the largest [w]x[h] box that fits its parent, centred. */
    static void fit(View video, int w, int h) {
        size(video, w, h, false);
    }

    /** Sizes [video] to the smallest [w]x[h] box that fills its parent, centred and cut. */
    static void cover(View video, int w, int h) {
        size(video, w, h, true);
    }

    private static void size(View video, int w, int h, boolean cover) {
        if (w <= 0 || h <= 0 || !(video.getParent() instanceof View)) {
            return;
        }
        View parent = (View) video.getParent();
        int pw = parent.getWidth();
        int ph = parent.getHeight();
        if (pw == 0 || ph == 0) {
            return;
        }
        int[] box = box(pw, ph, w, h, cover);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) video.getLayoutParams();
        lp.width = box[0];
        lp.height = box[1];
        video.setLayoutParams(lp);
    }
}
