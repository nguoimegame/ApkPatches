package app.jaecoo.extension.youtube;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;

/**
 * The panel's content: the video, large, with a seek bar, play/pause, back and forward 10 s and the
 * title. JaecooApp draws the collapse and close buttons itself. Main thread only.
 */
final class PanelUi {

    private static final long TICK_MS = 500;
    private static final long SKIP_MS = 10_000;

    private final Playback playback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final FrameLayout root;
    private final FrameLayout videoFrame;
    private final SurfaceView video;
    private final TextView empty;
    private final LinearLayout controls;
    private final TextView title;
    private final SeekBar seek;
    private final TextView time;
    private final TextView playPause;
    private boolean dragging;
    private boolean ticking;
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

    PanelUi(Context context, UiTheme theme, Playback playback) {
        this.playback = playback;
        root = new FrameLayout(context);
        root.setBackgroundColor(Color.BLACK);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        videoFrame = new FrameLayout(context);
        video = new SurfaceView(context);
        videoFrame.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(context);
        touch.setOnClickListener(v -> playback.toggle());
        videoFrame.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        empty = new TextView(context);
        empty.setText(theme.t("Chọn một video", "Pick a video"));
        empty.setTextColor(0xB0FFFFFF);
        empty.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(16));
        empty.setGravity(Gravity.CENTER);
        videoFrame.addView(empty, new FrameLayout.LayoutParams(-1, -1));
        videoFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> UiTheme.fit(video, videoW, videoH));
            }
        });
        column.addView(videoFrame, new LinearLayout.LayoutParams(-1, 0, 1f));

        controls = new LinearLayout(context);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setPadding(theme.dp(16), theme.dp(6), theme.dp(16), theme.dp(10));
        title = new TextView(context);
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(15));
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        controls.addView(title);
        seek = new SeekBar(context);
        seek.setMax(1000);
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
        time.setTextColor(0xB0FFFFFF);
        time.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(13));
        buttons.addView(time, new LinearLayout.LayoutParams(0, -2, 1f));
        buttons.addView(button(context, theme, "⏪ 10", v -> playback.seekBy(-SKIP_MS)));
        playPause = button(context, theme, "⏯", v -> playback.toggle());
        buttons.addView(playPause);
        buttons.addView(button(context, theme, "10 ⏩", v -> playback.seekBy(SKIP_MS)));
        View right = new View(context);
        buttons.addView(right, new LinearLayout.LayoutParams(0, 1, 1f));
        controls.addView(buttons);
        column.addView(controls);
        root.addView(column, new FrameLayout.LayoutParams(-1, -1));
        update();
    }

    View root() {
        return root;
    }

    SurfaceView videoView() {
        return video;
    }

    void onVideoSize(int w, int h) {
        videoW = w;
        videoH = h;
        UiTheme.fit(video, w, h);
    }

    /** Starts or stops the 500 ms refresh of the seek bar and time. */
    void setTicking(boolean on) {
        ticking = on;
        main.removeCallbacks(tick);
        if (on) {
            main.post(tick);
        }
    }

    /** Shows the current video's state now (title, empty text). */
    void update() {
        boolean has = playback.hasVideo();
        empty.setVisibility(has ? View.GONE : View.VISIBLE);
        controls.setVisibility(has ? View.VISIBLE : View.INVISIBLE);
        title.setText(playback.title());
        long d = playback.duration();
        long p = playback.position();
        if (!dragging) {
            seek.setProgress(d > 0 ? (int) (p * 1000 / d) : 0);
        }
        time.setText(format(p) + " / " + format(d));
        playPause.setText(playback.state() == EmbedContract.STATE_PLAYING ? "⏸" : "▶");
    }

    private static TextView button(Context context, UiTheme theme, String text, View.OnClickListener click) {
        TextView b = new TextView(context);
        b.setText(text);
        b.setTextColor(Color.WHITE);
        b.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(18));
        b.setGravity(Gravity.CENTER);
        b.setMinWidth(theme.dp(64));
        b.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0x33FFFFFF);
        bg.setCornerRadius(theme.dp(20));
        b.setBackground(bg);
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(theme.dp(6), 0, theme.dp(6), 0);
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
