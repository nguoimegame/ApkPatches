package app.jaecoo.extension.youtube;

import android.content.Context;
import android.content.res.ColorStateList;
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
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;

/**
 * The panel's content: the video over the whole panel, and over it a title bar (title, collapse,
 * close) and controls (seek bar, time, previous and next video, back and forward 10 s, play/pause, list)
 * that hide after a few seconds while the video plays; a tap on the video shows or hides them. With no video, or from
 * the list button while one plays, a grid of videos ({@link BrowsePane}) covers the panel. The whole panel is ours
 * (contract v2): JaecooApp draws no buttons. Main thread only.
 */
final class PanelUi {

    interface Actions extends HostButtons.Actions {
        /** A video of the grid was tapped: [ids] is the whole list, [index] the tapped one. */
        void onPlay(List<String> ids, int index);

        void onSignIn();

        /** The player took the grid's place: the host's search field goes away. */
        void onSearchDismissed();

        /** A search suggestion was tapped. */
        void onSuggestionPick(String query);
    }

    private static final long TICK_MS = 500;
    private static final long SKIP_MS = 10_000;
    private static final int SCRIM = 0xB0000000;

    private final Context context;
    private final Actions actions;
    private final Playback playback;
    private UiTheme theme;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final TextureView video;
    private final BrowsePane browse;
    private final ImageView backToVideo;
    private final LinearLayout topBar;
    /** The host's buttons in the title bar and in the grid's header. */
    private final LinearLayout topButtons;
    private final LinearLayout browseButtons;
    private final LinearLayout controls;
    private final TextView title;
    private final SeekBar seek;
    private final TextView time;
    private final Glyph playPauseGlyph;
    private final ImageView previous;
    private final ImageView next;
    private boolean browsing;
    private boolean listShown;
    private boolean dragging;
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

    PanelUi(Context context, UiTheme theme, Feed feed, ThumbLoader thumbs, ExecutorService loader, ExecutorService suggester, Playback playback,
            Actions actions) {
        this.context = context;
        this.actions = actions;
        this.playback = playback;
        this.theme = theme;
        root = new FrameLayout(context);
        root.setBackgroundColor(Color.BLACK);
        theme.round(root);

        video = new TextureView(context);
        root.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(context);
        root.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> UiTheme.fit(video, videoW, videoH));
            }
        });

        topBar = new LinearLayout(context);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(theme.dp(16), theme.dp(10), theme.dp(10), theme.dp(24));
        topBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {SCRIM, 0}));
        title = new TextView(context);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(16));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        topBar.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        topButtons = new LinearLayout(context);
        topButtons.setGravity(Gravity.CENTER_VERTICAL);
        topBar.addView(topButtons, new LinearLayout.LayoutParams(-2, -2));
        root.addView(topBar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(theme.dp(16), theme.dp(28), theme.dp(16), theme.dp(10));
        controls.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[] {SCRIM, 0}));
        seek = new SeekBar(context);
        seek.setMax(1000);
        seek.setProgressTintList(ColorStateList.valueOf(theme.accent));
        seek.setThumbTintList(ColorStateList.valueOf(theme.accent));
        seek.setProgressBackgroundTintList(ColorStateList.valueOf(0x66FFFFFF));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {}

            @Override
            public void onStartTrackingTouch(SeekBar bar) {
                dragging = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                touched();
                long d = playback.duration();
                if (d > 0) {
                    playback.seekTo(d * bar.getProgress() / 1000);
                }
            }
        });
        controls.addView(seek);
        LinearLayout buttons = new LinearLayout(context);
        buttons.setGravity(Gravity.CENTER_VERTICAL);
        time = new TextView(context);
        time.setTextColor(0xD0FFFFFF);
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
        buttons.addView(time, new LinearLayout.LayoutParams(0, -2, 1f));
        previous = control(context, theme, Glyph.Kind.PREVIOUS, 44, theme.t("Video trước", "Previous video"),
            v -> playback.previous());
        buttons.addView(previous);
        buttons.addView(control(context, theme, Glyph.Kind.REWIND, 44, theme.t("Lùi 10 giây", "Back 10 s"),
            v -> playback.seekBy(-SKIP_MS)));
        ImageView playPause = control(context, theme, Glyph.Kind.PAUSE, 56, theme.t("Phát / dừng", "Play / pause"),
            v -> playback.toggle());
        playPauseGlyph = (Glyph) playPause.getDrawable();
        buttons.addView(playPause);
        buttons.addView(control(context, theme, Glyph.Kind.FORWARD, 44, theme.t("Tới 10 giây", "Forward 10 s"),
            v -> playback.seekBy(SKIP_MS)));
        next = control(context, theme, Glyph.Kind.NEXT, 44, theme.t("Video tiếp theo", "Next video"),
            v -> playback.next());
        buttons.addView(next);
        LinearLayout right = new LinearLayout(context);
        right.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        right.addView(control(context, theme, Glyph.Kind.LIST, 44, theme.t("Danh sách", "List"),
            v -> openList()));
        buttons.addView(right, new LinearLayout.LayoutParams(0, -2, 1f));
        controls.addView(buttons);
        root.addView(controls, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        UiTheme dark = theme.onBlack();
        browse = new BrowsePane(context, dark, feed, thumbs, loader, suggester, true, new BrowsePane.Listener() {
            @Override
            public void onPlay(List<String> ids, int index) {
                browsing = false;
                touched();
                actions.onPlay(ids, index);
                update();
            }

            @Override
            public void onSignIn() {
                actions.onSignIn();
            }

            @Override
            public void onSuggestionPick(String query) {
                actions.onSuggestionPick(query);
            }

            @Override
            public void onRelated(String videoId, List<String> ids) {
                playback.suggest(videoId, ids);
            }

            @Override
            public void onLongPress() {
                // Card edit mode is the card's; the panel has nothing to edit.
            }
        });
        browse.view().setBackgroundColor(dark.background);
        browse.view().setPadding(theme.dp(16), theme.dp(10), theme.dp(16), 0);
        // Touches between the cells must not reach the video behind the grid.
        browse.view().setClickable(true);
        backToVideo = roundButton(context, theme, Glyph.Kind.BACK, theme.t("Về video", "Back to video"),
            v -> {
                browsing = false;
                update();
            });
        browse.header().addView(backToVideo);
        browseButtons = new LinearLayout(context);
        browseButtons.setGravity(Gravity.CENTER_VERTICAL);
        browse.header().addView(browseButtons, new LinearLayout.LayoutParams(-2, -2));
        showHostButtons();
        root.addView(browse.view(), new FrameLayout.LayoutParams(-1, -1));

        // A tap on the video shows the bars, or hides them when they show.
        touch.setOnClickListener(v -> {
            lastTouch = controls.getVisibility() == View.VISIBLE ? 0 : SystemClock.uptimeMillis();
            update();
        });
        update();
    }

    View root() {
        return root;
    }

    /** The host's look changed: the corners and the host's buttons follow it (the player stays black and white). */
    void setTheme(UiTheme theme) {
        this.theme = theme;
        theme.round(root);
        browse.setTheme(theme.onBlack());
        showHostButtons();
    }

    /** The host's buttons, or the v4 ones for a host that names none, in the title bar and the grid's header. */
    private void showHostButtons() {
        List<String> ids = theme.panelButtons != null ? theme.panelButtons : HostButtons.LEGACY_PANEL;
        topButtons.removeAllViews();
        browseButtons.removeAllViews();
        for (String id : HostButtons.forPlayer(ids)) {
            topButtons.addView(roundButton(context, theme, HostButtons.glyph(id), HostButtons.label(theme, id),
                v -> HostButtons.press(actions, id)));
        }
        for (String id : ids) {
            browseButtons.addView(roundButton(context, theme, HostButtons.glyph(id), HostButtons.label(theme, id),
                v -> HostButtons.press(actions, id)));
        }
    }

    TextureView videoView() {
        return video;
    }

    void onVideoSize(int w, int h) {
        videoW = w;
        videoH = h;
        UiTheme.fit(video, w, h);
    }

    /** Starts or stops the 500 ms refresh of the seek bar, time and bars. */
    void setTicking(boolean on) {
        ticking = on;
        main.removeCallbacks(tick);
        if (on) {
            touched();
            main.post(tick);
        }
    }

    /** The host's search field: the grid shows the results of [query] (an empty one goes back to the tabs). */
    void search(String query) {
        boolean any = query != null && !query.trim().isEmpty();
        if (any) {
            browsing = true;
            touched();
        }
        browse.search(query);
        update();
    }

    /** What the host's focused search field holds (null: no focus): suggestions go over the grid. */
    void suggest(String query) {
        browse.suggest(query);
    }

    /** A video did not play: the grid is back (there is no video now), with the reason over it. */
    void showError(int code) {
        update();
        browse.showError(code);
    }

    void release() {
        setTicking(false);
        browse.release();
    }

    /** Shows the current video's state now (title, grid, bars). */
    void update() {
        boolean has = playback.hasVideo();
        boolean playing = playback.state() == EmbedContract.STATE_PLAYING;
        browsing = browsing && has;
        boolean grid = !has || browsing;
        if (listShown && !grid) {
            browse.suggest(null);
            actions.onSearchDismissed();
        }
        listShown = grid;
        boolean shown = !grid && PanelControls.visible(has, playing, dragging, SystemClock.uptimeMillis(), lastTouch);
        if (grid) {
            browse.open();
        }
        browse.view().setVisibility(grid ? View.VISIBLE : View.GONE);
        backToVideo.setVisibility(has ? View.VISIBLE : View.GONE);
        browse.setPlaying(playback.videoId());
        topBar.setVisibility(shown ? View.VISIBLE : View.GONE);
        controls.setVisibility(shown ? View.VISIBLE : View.GONE);
        title.setText(playback.title());
        long d = playback.duration();
        long p = playback.position();
        if (!dragging) {
            seek.setProgress(d > 0 ? (int) (p * 1000 / d) : 0);
        }
        time.setText(format(p) + " / " + format(d));
        playPauseGlyph.setKind(playing ? Glyph.Kind.PAUSE : Glyph.Kind.PLAY);
        enable(previous, playback.hasPrevious());
        enable(next, playback.hasNext());
    }

    /** The grid over the playing video, on what to watch next. */
    private void openList() {
        browsing = true;
        browse.showRelated(playback.videoId());
    }

    private static void enable(View button, boolean on) {
        button.setEnabled(on);
        button.setAlpha(on ? 1f : 0.35f);
    }

    private void touched() {
        lastTouch = SystemClock.uptimeMillis();
    }

    private ImageView roundButton(Context context, UiTheme theme, Glyph.Kind kind, String label,
                                  View.OnClickListener click) {
        ImageView b = theme.icon(context, kind, Color.WHITE, 0x66000000, 44, label);
        b.setOnClickListener(v -> {
            touched();
            click.onClick(v);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(theme.dp(44), theme.dp(44));
        lp.setMarginStart(theme.dp(8));
        b.setLayoutParams(lp);
        return b;
    }

    private ImageView control(Context context, UiTheme theme, Glyph.Kind kind, float sizeDp, String label,
                              View.OnClickListener click) {
        ImageView b = theme.icon(context, kind, Color.WHITE, 0x33FFFFFF, sizeDp, label);
        b.setOnClickListener(v -> {
            touched();
            click.onClick(v);
            update();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(theme.dp(sizeDp), theme.dp(sizeDp));
        lp.setMargins(theme.dp(10), 0, theme.dp(10), 0);
        b.setLayoutParams(lp);
        return b;
    }

    private static String format(long ms) {
        long s = Math.max(0, ms / 1000);
        long h = s / 3600;
        return h > 0
            ? String.format(Locale.US, "%d:%02d:%02d", h, (s / 60) % 60, s % 60)
            : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }
}
