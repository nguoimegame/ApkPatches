package app.jaecoo.extension.youtube;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Collection;
import java.util.List;

/**
 * What YouTube offers for the host's search field (the search history while it is empty), dropped down over the top of
 * a video list while the field has the focus. The list stays where it is underneath. Main thread only.
 */
final class SuggestDropdown {

    interface Listener {
        void onPick(String query);
    }

    /** The card's own background is clear (the host's glass shows), so the dropdown needs a solid one. */
    private static final int NIGHT_BG = 0xFF26262A;
    private static final int DAY_BG = 0xFFFFFFFF;

    private final Context context;
    private final Listener listener;
    private final float rowDp;
    private final ScrollView root;
    private final LinearLayout rows;

    SuggestDropdown(Context context, boolean large, Listener listener) {
        this.context = context;
        this.listener = listener;
        this.rowDp = large ? 52 : 44;
        root = new ScrollView(context);
        root.setVisibility(View.GONE);
        // Touches between the rows must not reach the videos underneath.
        root.setClickable(true);
        root.setClipToOutline(true);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        root.addView(rows);
    }

    View view() {
        return root;
    }

    boolean isShown() {
        return root.getVisibility() == View.VISIBLE;
    }

    /** Shows [terms]; the ones in [history] carry a clock, the others a magnifier. */
    void show(UiTheme theme, List<String> terms, Collection<String> history) {
        if (terms.isEmpty()) {
            hide();
            return;
        }
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.night ? NIGHT_BG : DAY_BG);
        bg.setCornerRadius(theme.dp(12));
        bg.setStroke(Math.max(1, theme.dp(1)), (theme.text & 0x00FFFFFF) | 0x26000000);
        root.setBackground(bg);
        root.setElevation(theme.dp(6));
        rows.removeAllViews();
        rows.setPadding(0, theme.dp(4), 0, theme.dp(4));
        for (String term : terms) {
            rows.addView(row(theme, term, history.contains(term)), new LinearLayout.LayoutParams(-1, theme.dp(rowDp)));
        }
        root.scrollTo(0, 0);
        root.setVisibility(View.VISIBLE);
    }

    void hide() {
        root.setVisibility(View.GONE);
        rows.removeAllViews();
    }

    private View row(UiTheme theme, String term, boolean searchedBefore) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(theme.dp(14), 0, theme.dp(14), 0);
        ImageView icon = new ImageView(context);
        icon.setImageDrawable(new Glyph(searchedBefore ? Glyph.Kind.HISTORY : Glyph.Kind.SEARCH, theme.secondary));
        row.addView(icon, new LinearLayout.LayoutParams(theme.dp(20), theme.dp(20)));
        TextView text = new TextView(context);
        text.setText(term);
        text.setTextColor(theme.text);
        text.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(rowDp > 44 ? 16 : 14));
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setPadding(theme.dp(14), 0, 0, 0);
        row.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setOnClickListener(v -> listener.onPick(term));
        return row;
    }
}
