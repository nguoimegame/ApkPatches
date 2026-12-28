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

    interface Actions extends HostButtons.Actions {
        /** A video of the list was tapped: [ids] is the whole list, [index] the tapped one. */
        void onPlay(List<String> ids, int index);

        /** From the player to the list; the video goes on playing. */
        void onBackToList();

        /** From the "now playing" bar back to the video. */
        void onBackToPlayer();

        void onLongPress();

        /** A sideways swipe, for the host's card row (EmbedContract.DRAG_*). */
        void onRowDrag(int phase, int value);

        void onSignIn();

        /** The player took the list's place: the host's search field goes away. */
        void onSearchDismissed();

        /** A search suggestion was tapped. */
        void onSuggestionPick(String query);
    }

    private static final long TICK_MS = 500;

    private final Context context;
    private final Playback playback;
    private final Actions actions;
    private final Handler main = new Handler(Looper.getMainLooper());

    private UiTheme theme;
    private final RowDragLayout root;
    private final LinearLayout listPane;
    private final BrowsePane browse;
    /** The host's buttons in the list header (split, expand or collapse, close...). */
    private final LinearLayout headerButtons;
    private final LinearLayout nowBar;
    private final TextView nowTitle;
    private final ImageView nowToggle;
    private final ImageView nowStop;
    private final FrameLayout playerPane;
    private final TextureView video;
    private final ImageView back;
    /** The host's buttons over the video, top right. */
    private final LinearLayout playerButtons;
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

    CardUi(Context context, UiTheme theme, Feed feed, ThumbLoader thumbs, ExecutorService loader, ExecutorService suggester, Playback playback,
           Actions actions) {
        this.context = context;
        this.theme = theme;
        this.playback = playback;
        this.actions = actions;

        root = new RowDragLayout(context, actions::onRowDrag);
        View.OnLongClickListener longPress = v -> {
            actions.onLongPress();
            return true;
        };

        listPane = new LinearLayout(context);
        listPane.setOrientation(LinearLayout.VERTICAL);
        // The list keeps off the card's edge; the playing video fills it to the round corners.
        listPane.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), 0);
        browse = new BrowsePane(context, theme, feed, thumbs, loader, suggester, false, new BrowsePane.Listener() {
            @Override
            public void onPlay(List<String> ids, int index) {
                actions.onPlay(ids, index);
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
                actions.onLongPress();
            }
        });
        headerButtons = new LinearLayout(context);
        headerButtons.setGravity(Gravity.CENTER_VERTICAL);
        browse.header().addView(headerButtons, new LinearLayout.LayoutParams(-2, -2));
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
        back.setOnClickListener(v -> {
            browse.showRelated(playback.videoId());
            actions.onBackToList();
        });
        playerButtons = new LinearLayout(context);
        playerButtons.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams playerButtonsLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        playerButtonsLp.setMargins(0, theme.dp(6), theme.dp(6), 0);
        playerPane.addView(playerButtons, playerButtonsLp);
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

    /** The host's row moves sideways: it gets the sideways swipes. */
    void setRowDrag(boolean enabled) {
        root.setRowDrag(enabled);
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
            browse.suggest(null);
            actions.onSearchDismissed();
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

    /** While the panel is open the expand button collapses it (when the host sends no buttons of its own). */
    void setPanelOpen(boolean open) {
        panelOpen = open;
        showHostButtons();
    }

    /** The host's buttons, or the v4 ones for a host that names none, in the header and over the video. */
    private void showHostButtons() {
        List<String> ids = theme.cardButtons != null ? theme.cardButtons : HostButtons.legacyCard(panelOpen);
        headerButtons.removeAllViews();
        playerButtons.removeAllViews();
        List<String> overVideo = HostButtons.forPlayer(ids);
        for (String id : ids) {
            ImageView header = theme.icon(context, HostButtons.glyph(id), theme.text, 0, 32, HostButtons.label(theme, id));
            header.setOnClickListener(v -> HostButtons.press(actions, id));
            LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32));
            headerLp.setMarginStart(theme.dp(4));
            headerButtons.addView(header, headerLp);
            if (!overVideo.contains(id)) {
                continue;
            }

            ImageView player = theme.icon(context, HostButtons.glyph(id), Color.WHITE, 0x80000000, 34,
                HostButtons.label(theme, id));
            player.setOnClickListener(v -> {
                lastTouch = SystemClock.uptimeMillis();
                HostButtons.press(actions, id);
            });
            LinearLayout.LayoutParams playerLp = new LinearLayout.LayoutParams(theme.dp(34), theme.dp(34));
            playerLp.setMarginStart(theme.dp(6));
            playerButtons.addView(player, playerLp);
        }
    }

    /** The host's search field: the list shows the results of [query] (an empty one goes back to the tabs). */
    void search(String query) {
        browse.search(query);
    }

    /** What the host's focused search field holds (null: no focus): suggestions go over the list. */
    void suggest(String query) {
        browse.suggest(query);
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
        playerButtons.setVisibility(visibility);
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
        showHostButtons();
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
