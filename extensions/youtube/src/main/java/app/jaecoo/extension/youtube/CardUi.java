package app.jaecoo.extension.youtube;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * The card's content, drawn in YouTube's process for JaecooApp's JLauncher card: the lists ({@link BrowsePane}) with a
 * "now playing" bar while a video goes on behind them, or the video playing in the card and filling it, its buttons
 * hiding after a few seconds. The whole card is ours (contract v2): the expand button (collapse while the panel is
 * open) is here too. Main thread only.
 */
final class CardUi {

    interface Actions {
        /** A video of the list was tapped: [ids] is the whole list, [index] the tapped one. */
        void onPlay(List<String> ids, int index);

        /** From the player to the list; the video goes on playing. */
        void onBackToList();

        /** From the "now playing" bar back to the video. */
        void onBackToPlayer();

        void onLongPress();

        void onSignIn();

        void onExpand();

        void onCollapse();

        void onSplit();
    }

    private static final long TICK_MS = 500;

    private final Context context;
    private final Playback playback;
    private final Handler main = new Handler(Looper.getMainLooper());

    private UiTheme theme;
    private final FrameLayout root;
    private final LinearLayout listPane;
    private final BrowsePane browse;
    private final ImageView split;
    private final ImageView expand;
    private final LinearLayout nowBar;
    private final TextView nowTitle;
    private final ImageView nowToggle;
    private final ImageView nowStop;
    private final FrameLayout playerPane;
    private final TextureView video;
    private final ImageView back;
    private final ImageView playerSplit;
    private final ImageView playerExpand;
    private final ImageView previous;
    private final ImageView next;
    private final View progress;
    private boolean panelOpen;
    private boolean hasPrevious;
    private boolean hasNext;
    private boolean ticking;
    private long lastTouch;
    private int videoW;
    private int videoH;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!ticking) {
                return;
            }
            update();
            main.postDelayed(this, TICK_MS);
        }
    };

    CardUi(Context context, UiTheme theme, Feed feed, ThumbLoader thumbs, ExecutorService loader, Playback playback,
           Actions actions) {
        this.context = context;
        this.theme = theme;
        this.playback = playback;

        root = new FrameLayout(context);
        View.OnLongClickListener longPress = v -> {
            actions.onLongPress();
            return true;
        };

        listPane = new LinearLayout(context);
        listPane.setOrientation(LinearLayout.VERTICAL);
        // The list keeps off the card's edge; the playing video fills it to the round corners.
        listPane.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), 0);
        browse = new BrowsePane(context, theme, feed, thumbs, loader, false, new BrowsePane.Listener() {
            @Override
            public void onPlay(List<String> ids, int index) {
                actions.onPlay(ids, index);
            }

            @Override
            public void onSignIn() {
                actions.onSignIn();
            }

            @Override
            public void onLongPress() {
                actions.onLongPress();
            }
        });
        split = theme.icon(context, Glyph.Kind.SPLIT, theme.text, 0, 32, theme.t("Chia đôi màn hình", "Split screen"));
        split.setOnClickListener(v -> actions.onSplit());
        LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32));
        splitLp.setMarginStart(theme.dp(4));
        browse.header().addView(split, splitLp);
        expand = theme.icon(context, Glyph.Kind.EXPAND, theme.text, 0, 32, theme.t("Mở rộng", "Expand"));
        expand.setOnClickListener(v -> {
            if (panelOpen) {
                actions.onCollapse();
            } else {
                actions.onExpand();
            }
        });
        LinearLayout.LayoutParams expandLp = new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32));
        expandLp.setMarginStart(theme.dp(4));
        browse.header().addView(expand, expandLp);
        listPane.addView(browse.view(), new LinearLayout.LayoutParams(-1, 0, 1f));

        nowBar = new LinearLayout(context);
        nowBar.setGravity(Gravity.CENTER_VERTICAL);
        nowBar.setPadding(theme.dp(12), theme.dp(4), theme.dp(6), theme.dp(4));
        nowBar.setOnClickListener(v -> actions.onBackToPlayer());
        nowBar.setOnLongClickListener(longPress);
        nowTitle = new TextView(context);
        nowTitle.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(13));
        nowTitle.setSingleLine(true);
        nowTitle.setEllipsize(TextUtils.TruncateAt.END);
        nowBar.addView(nowTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        nowToggle = theme.icon(context, Glyph.Kind.PAUSE, theme.text, 0, 36, theme.t("Phát / dừng", "Play / pause"));
        nowToggle.setOnClickListener(v -> {
            playback.toggle();
            update();
        });
        nowBar.addView(nowToggle, new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36)));
        nowStop = theme.icon(context, Glyph.Kind.CLOSE, theme.text, 0, 36, theme.t("Dừng phát", "Stop"));
        nowStop.setOnClickListener(v -> playback.stop());
        nowBar.addView(nowStop, new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36)));
        nowBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams nowLp = new LinearLayout.LayoutParams(-1, -2);
        nowLp.setMargins(0, theme.dp(4), 0, theme.dp(6));
        listPane.addView(nowBar, nowLp);
        root.addView(listPane, new FrameLayout.LayoutParams(-1, -1));

        playerPane = new FrameLayout(context);
        playerPane.setBackgroundColor(Color.BLACK);
        video = new TextureView(context);
        playerPane.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(context);
        touch.setOnLongClickListener(longPress);
        playerPane.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        back = playerButton(Glyph.Kind.BACK, theme.t("Danh sách", "List"), Gravity.TOP | Gravity.START, 6, 6, 0, 0);
        back.setOnClickListener(v -> actions.onBackToList());
        playerSplit = playerButton(Glyph.Kind.SPLIT, theme.t("Chia đôi màn hình", "Split screen"),
            Gravity.TOP | Gravity.END, 0, 6, 46, 0);
        playerSplit.setOnClickListener(v -> actions.onSplit());
        playerExpand = playerButton(Glyph.Kind.EXPAND, theme.t("Mở rộng", "Expand"), Gravity.TOP | Gravity.END,
            0, 6, 6, 0);
        playerExpand.setOnClickListener(v -> actions.onExpand());
        previous = playerButton(Glyph.Kind.PREVIOUS, theme.t("Video trước", "Previous video"),
            Gravity.BOTTOM | Gravity.START, 6, 0, 0, 6);
        previous.setOnClickListener(v -> {
            lastTouch = SystemClock.uptimeMillis();
            playback.previous();
        });
        next = playerButton(Glyph.Kind.NEXT, theme.t("Video tiếp theo", "Next video"),
            Gravity.BOTTOM | Gravity.END, 0, 0, 6, 6);
        next.setOnClickListener(v -> {
            lastTouch = SystemClock.uptimeMillis();
            playback.next();
        });
        progress = new View(context);
        progress.setPivotX(0f);
        progress.setScaleX(0f);
        playerPane.addView(progress, new FrameLayout.LayoutParams(-1, theme.dp(2), Gravity.BOTTOM | Gravity.START));
        // The first tap brings the hidden buttons back; a tap while they show plays or pauses.
        touch.setOnClickListener(v -> {
            if (back.getVisibility() == View.VISIBLE) {
                playback.toggle();
            }
            lastTouch = SystemClock.uptimeMillis();
            update();
        });
        playerPane.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> UiTheme.cover(video, videoW, videoH));
            }
        });
        playerPane.setVisibility(View.GONE);
        root.addView(playerPane, new FrameLayout.LayoutParams(-1, -1));

        applyTheme();
        browse.open();
    }

    View root() {
        return root;
    }

    TextureView videoView() {
        return video;
    }

    void setTheme(UiTheme newTheme) {
        theme = newTheme;
        browse.setTheme(theme);
        applyTheme();
    }

    /** The lists; [nowPlaying] adds the bar of the video that goes on behind them. */
    void showList(boolean nowPlaying) {
        playerPane.setVisibility(View.GONE);
        listPane.setVisibility(View.VISIBLE);
        nowBar.setVisibility(nowPlaying ? View.VISIBLE : View.GONE);
        setTicking(nowPlaying);
        update();
    }

    void showPlayer() {
        if (playerPane.getVisibility() != View.VISIBLE) {
            lastTouch = SystemClock.uptimeMillis();
        }
        listPane.setVisibility(View.GONE);
        playerPane.setVisibility(View.VISIBLE);
        setTicking(true);
        update();
    }

    void onVideoSize(int w, int h) {
        videoW = w;
        videoH = h;
        UiTheme.cover(video, w, h);
    }

    /** Previous and next show only where the queue has a video to go to. */
    void setQueue(boolean previousOne, boolean nextOne) {
        hasPrevious = previousOne;
        hasNext = nextOne;
    }

    /** While the panel is open the expand button collapses it. */
    void setPanelOpen(boolean open) {
        panelOpen = open;
        ((Glyph) expand.getDrawable()).setKind(open ? Glyph.Kind.COLLAPSE : Glyph.Kind.EXPAND);
        expand.setContentDescription(open ? theme.t("Thu nhỏ", "Collapse") : theme.t("Mở rộng", "Expand"));
    }

    /** A playback error: a short message over the list. */
    void showError(int code) {
        showList(false);
        browse.showError(code);
    }

    void release() {
        setTicking(false);
        browse.release();
    }

    private void setTicking(boolean on) {
        if (on == ticking) {
            return;
        }
        ticking = on;
        main.removeCallbacks(tick);
        if (on) {
            main.postDelayed(tick, TICK_MS);
        }
    }

    /** The playing video's state now: the marked row, the bar, the buttons and the progress line. */
    private void update() {
        boolean has = playback.hasVideo();
        boolean playing = playback.state() == EmbedContract.STATE_PLAYING;
        browse.setPlaying(playback.videoId());
        nowTitle.setText(playback.title());
        ((Glyph) nowToggle.getDrawable()).setKind(playing ? Glyph.Kind.PAUSE : Glyph.Kind.PLAY);
        boolean shown = PanelControls.visible(has, playing, false, SystemClock.uptimeMillis(), lastTouch);
        int visibility = shown ? View.VISIBLE : View.GONE;
        back.setVisibility(visibility);
        playerSplit.setVisibility(visibility);
        playerExpand.setVisibility(visibility);
        previous.setVisibility(shown && hasPrevious ? View.VISIBLE : View.GONE);
        next.setVisibility(shown && hasNext ? View.VISIBLE : View.GONE);
        long duration = playback.duration();
        progress.setScaleX(has && duration > 0 ? Math.min(1f, playback.position() / (float) duration) : 0f);
    }

    private ImageView playerButton(Glyph.Kind kind, String label, int gravity, float left, float top, float right,
                                   float bottom) {
        ImageView b = theme.icon(context, kind, Color.WHITE, 0x80000000, 34, label);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(theme.dp(34), theme.dp(34), gravity);
        lp.setMargins(theme.dp(left), theme.dp(top), theme.dp(right), theme.dp(bottom));
        playerPane.addView(b, lp);
        return b;
    }

    private void applyTheme() {
        root.setBackgroundColor(theme.background);
        theme.round(root);
        ((Glyph) split.getDrawable()).setColor(theme.text);
        ((Glyph) expand.getDrawable()).setColor(theme.text);
        ((Glyph) nowToggle.getDrawable()).setColor(theme.text);
        ((Glyph) nowStop.getDrawable()).setColor(theme.text);
        nowTitle.setTextColor(theme.text);
        GradientDrawable bar = new GradientDrawable();
        bar.setColor((theme.text & 0x00FFFFFF) | 0x1A000000);
        bar.setCornerRadius(theme.dp(12));
        nowBar.setBackground(bar);
        progress.setBackgroundColor(theme.accent);
    }
}
