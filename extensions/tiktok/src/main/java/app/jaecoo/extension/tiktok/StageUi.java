package app.jaecoo.extension.tiktok;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup.LayoutParams;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/**
 * The content of the card and of the panel: one video over the whole stage, the author and text at the bottom, the
 * buttons that place it in JLauncher at the top. The video follows the finger up and down; past {@link #COMMIT_PART} of
 * the height (or on a fling) the neighbour takes over. A tap plays or pauses. When there is no video to show a
 * message takes its place. Main thread only.
 */
final class StageUi {

    interface Actions {
        void onTap();

        /** @param step 1: the next video slid in, or was asked for at the end of the feed; -1: the previous one */
        void onStep(int step);

        /** The next video slid in by itself, after {@link #slideNext}. */
        void onAutoStep();

        void onLongPress();

        /** A sideways swipe on the card, for the host's card row (EmbedContract.DRAG_*). */
        void onRowDrag(int phase, int value);

        void onRetry();

        void onOpenApp();

        void onExpand();

        void onCollapse();

        void onSplit();

        void onClose();

        /** The auto scroll button. */
        void onAutoNext();
    }

    /** What happens after the last video of the feed, for {@link #setMore}. */
    static final int MORE_NONE = 0;
    static final int MORE_LOADING = 1;
    static final int MORE_FAILED = 2;

    private static final int WHITE = Color.WHITE;
    private static final int BACKGROUND = 0xFF101012;
    private static final int BUTTON_BACKGROUND = 0x66000000;
    private static final int NOTE_BACKGROUND = 0xCC000000;
    private static final float COMMIT_PART = 0.18f;
    private static final float FLING_DP = 700f;
    /** How little the video follows the finger when there is nothing to go to. */
    private static final float END_RESISTANCE = 0.2f;
    private static final long SLIDE_MS = 180;
    /** The cover behind the video: this many pixels wide, stretched over the stage, is a blur. */
    private static final int BACKDROP_PIXELS = 12;
    private static final float BACKDROP_ALPHA = 0.3f;

    private final boolean isPanel;
    private final Actions actions;
    private final CoverLoader covers;
    private final Context context;

    private final RowDragLayout root;
    private final ImageView backdrop;
    private final FrameLayout page;
    private final TextureView video;
    private final ImageView cover;
    private final ImageView neighbour;
    private final ImageView play;
    private final ProgressBar loading;
    private final LinearLayout caption;
    private final TextView author;
    private final TextView text;
    private final LinearLayout buttons;
    private final LinearLayout message;
    private final TextView messageText;
    private final TextView messageButton;
    private final TextView moreNote;

    private UiTheme theme;
    private Clip clip;
    private Clip next;
    private Clip previous;
    private int videoWidth;
    private int videoHeight;
    private int coverWidth;
    private int coverHeight;
    private int error;
    private int state;
    /** The panel shows the video: this card only shows the cover and the way back. */
    private boolean away;
    private boolean dragging;
    private boolean autoNext;
    private boolean sliding;
    private int neighbourStep;

    StageUi(Context context, UiTheme theme, boolean isPanel, CoverLoader covers, Actions actions) {
        this.context = context;
        this.isPanel = isPanel;
        this.covers = covers;
        this.actions = actions;
        root = new RowDragLayout(context, actions::onRowDrag);
        root.setBackgroundColor(BACKGROUND);
        backdrop = image();
        backdrop.setAlpha(BACKDROP_ALPHA);
        root.addView(backdrop, centred());
        page = new FrameLayout(context);
        video = new TextureView(context);
        cover = image();
        neighbour = image();
        neighbour.setVisibility(View.GONE);
        page.addView(video, centred());
        page.addView(cover, centred());
        root.addView(page, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        root.addView(neighbour, centred());

        play = new ImageView(context);
        root.addView(play, centred());
        loading = new ProgressBar(context);
        root.addView(loading, centred());

        caption = column();
        author = label(true);
        text = label(false);
        text.setEllipsize(TextUtils.TruncateAt.END);
        caption.addView(author);
        caption.addView(text);
        root.addView(caption, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM));

        message = column();
        message.setGravity(Gravity.CENTER_HORIZONTAL);
        messageText = label(false);
        messageText.setGravity(Gravity.CENTER);
        messageButton = label(true);
        messageButton.setGravity(Gravity.CENTER);
        message.addView(messageText);
        message.addView(messageButton, new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT));
        root.addView(message, new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_VERTICAL));

        moreNote = label(false);
        moreNote.setGravity(Gravity.CENTER);
        moreNote.setVisibility(View.GONE);
        root.addView(moreNote, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        buttons = new LinearLayout(context);
        root.addView(buttons, new FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END));

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                root.post(this::fit);
            }
        });
        watchTouch();
        setTheme(theme);
        render();
    }

    View root() {
        return root;
    }

    TextureView videoView() {
        return video;
    }

    void setTheme(UiTheme theme) {
        this.theme = theme;
        theme.round(root);
        root.setRowDrag(!isPanel && theme.rowDrag);
        int pad = theme.dp(12);
        caption.setPadding(pad, theme.dp(28), pad, pad);
        message.setPadding(pad, pad, pad, pad);
        size(author, isPanel ? 18 : 14);
        size(text, isPanel ? 16 : 13);
        size(messageText, 14);
        size(messageButton, 14);
        int padH = theme.dp(18);
        int padV = theme.dp(10);
        messageButton.setPadding(padH, padV, padH, padV);
        GradientDrawable chip = new GradientDrawable();
        chip.setCornerRadius(theme.dp(22));
        chip.setColor(theme.accent);
        messageButton.setBackground(chip);
        ((LinearLayout.LayoutParams) messageButton.getLayoutParams()).topMargin = theme.dp(12);
        size(moreNote, 14);
        moreNote.setPadding(pad, theme.dp(8), pad, theme.dp(8));
        GradientDrawable note = new GradientDrawable();
        note.setCornerRadius(theme.dp(18));
        note.setColor(NOTE_BACKGROUND);
        moreNote.setBackground(note);
        FrameLayout.LayoutParams noteAt = (FrameLayout.LayoutParams) moreNote.getLayoutParams();
        // Below the buttons.
        noteAt.topMargin = theme.dp(62);
        noteAt.leftMargin = pad;
        noteAt.rightMargin = pad;
        play.setImageDrawable(new Glyph(Glyph.Kind.PLAY, WHITE));
        play.setBackground(circle());
        int playSize = theme.dp(isPanel ? 72 : 56);
        int playPad = theme.dp(isPanel ? 18 : 14);
        play.setPadding(playPad, playPad, playPad, playPad);
        square(play, playSize);
        square(loading, theme.dp(40));
        buildButtons();
        render();
    }

    /** The video shown and the two a swipe leads to; any may be null. */
    void setClips(Clip current, Clip next, Clip previous) {
        this.next = next;
        this.previous = previous;
        if (current != clip) {
            clip = current;
            videoWidth = current == null ? 0 : current.width;
            videoHeight = current == null ? 0 : current.height;
            cover.setAlpha(1f);
            coverWidth = videoWidth;
            coverHeight = videoHeight;
            covers.load(current == null ? "" : current.cover, cover, this::onCover);
            fit();
        }
        if (next != null) {
            covers.warm(next.cover);
        }
        render();
    }

    void setState(int state, int error, boolean away) {
        if (state == EmbedContract.STATE_IDLE || away) {
            cover.setAlpha(1f);
        }
        this.state = state;
        this.error = error;
        this.away = away;
        fit();
        render();
    }

    /** One of the MORE_ values: the driver swiped past the last video. */
    void setMore(int more) {
        if (more == MORE_LOADING) {
            moreNote.setText(theme.t("Đang tải video mới…", "Loading new videos…"));
        } else if (more == MORE_FAILED) {
            moreNote.setText(theme.t("Chưa có video mới, vuốt lên để thử lại", "No new videos yet, swipe up to try again"));
        }
        moreNote.setVisibility(more == MORE_NONE || away || error != 0 ? View.GONE : View.VISIBLE);
    }

    void setAutoNext(boolean on) {
        if (autoNext != on) {
            autoNext = on;
            buildButtons();
            render();
        }
    }

    /** A finger is on the video, or it is sliding. */
    boolean busy() {
        return dragging || sliding;
    }

    /** Slides to the next video as a swipe would. Only when not {@link #busy} and there is a next one. */
    void slideNext() {
        if (root.getHeight() == 0) {
            actions.onAutoStep();
            return;
        }
        drag(-1f);
        release(1, true);
    }

    /** The video itself is on the stage now: its cover goes. */
    void onFirstFrame() {
        if (!away) {
            cover.setAlpha(0f);
        }
    }

    void onVideoSize(int width, int height) {
        if (width > 0 && height > 0) {
            videoWidth = width;
            videoHeight = height;
            fit();
        }
    }

    private void onCover(Bitmap bitmap) {
        coverWidth = bitmap.getWidth();
        coverHeight = bitmap.getHeight();
        int height = Math.max(1, BACKDROP_PIXELS * coverHeight / coverWidth);
        backdrop.setImageBitmap(Bitmap.createScaledBitmap(bitmap, BACKDROP_PIXELS, height, true));
        fit();
    }

    private void render() {
        boolean noVideo = error != 0 || clip == null;
        backdrop.setVisibility(noVideo ? View.INVISIBLE : View.VISIBLE);
        page.setVisibility(noVideo ? View.INVISIBLE : View.VISIBLE);
        caption.setVisibility(noVideo ? View.GONE : View.VISIBLE);
        message.setVisibility(error != 0 ? View.VISIBLE : View.GONE);
        boolean waiting = !away && error == 0 && (clip == null || state == EmbedContract.STATE_LOADING);
        loading.setVisibility(waiting ? View.VISIBLE : View.GONE);
        boolean paused = state == EmbedContract.STATE_IDLE || state == EmbedContract.STATE_PAUSED;
        play.setVisibility(!noVideo && !away && paused ? View.VISIBLE : View.GONE);
        if (clip != null) {
            author.setText(clip.author.isEmpty() ? "TikTok" : "@" + clip.author);
            text.setText(clip.text);
            text.setVisibility(clip.text.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (error != 0) {
            renderError();
        }
        for (int i = 0; i < buttons.getChildCount() && !isPanel; i++) {
            View button = buttons.getChildAt(i);
            // Away, only the way back and split: the video is not on this card.
            boolean shown = button.getTag() == Glyph.Kind.SPLIT || (button.getTag() == Glyph.Kind.COLLAPSE) == away;
            button.setVisibility(shown ? View.VISIBLE : View.GONE);
        }
    }

    private void renderError() {
        String line;
        String button = theme.t("Thử lại", "Try again");
        switch (error) {
            case EmbedContract.ERROR_TERMS:
                line = theme.t("Mở TikTok một lần để đồng ý điều khoản, rồi quay lại đây",
                    "Open TikTok once to accept its terms, then come back here");
                button = theme.t("Mở TikTok", "Open TikTok");
                break;
            case EmbedContract.ERROR_UNSUPPORTED_BUILD:
                line = theme.t("Phiên bản TikTok này không được hỗ trợ", "This TikTok version is not supported");
                button = null;
                break;
            case EmbedContract.ERROR_VIDEOS_FAIL:
                line = theme.t("Video không phát được", "The videos do not play");
                break;
            default:
                line = theme.t("Không tải được video TikTok", "Could not load TikTok videos");
                break;
        }
        messageText.setText(line);
        messageButton.setText(button);
        messageButton.setVisibility(button == null ? View.GONE : View.VISIBLE);
        messageButton.setOnClickListener(v -> {
            if (error == EmbedContract.ERROR_TERMS) {
                actions.onOpenApp();
            } else {
                actions.onRetry();
            }
        });
    }

    private void buildButtons() {
        buttons.removeAllViews();
        int margin = theme.dp(6);
        buttons.setPadding(margin, margin, margin, margin);
        if (!(isPanel && theme.inSplit)) {
            addButton(Glyph.Kind.AUTO_NEXT, autoNext ? theme.t("Tắt tự cuộn", "Auto scroll off")
                : theme.t("Bật tự cuộn", "Auto scroll on"), v -> actions.onAutoNext());
            if (autoNext) {
                GradientDrawable on = circle();
                on.setColor(theme.accent);
                buttons.getChildAt(buttons.getChildCount() - 1).setBackground(on);
            }
            addButton(Glyph.Kind.SPLIT, theme.t("Chia đôi màn hình", "Split screen"), v -> actions.onSplit());
        }
        if (isPanel && theme.inSplit) {
            addButton(Glyph.Kind.CLOSE, theme.t("Đóng", "Close"), v -> actions.onClose());
        } else if (isPanel) {
            addButton(Glyph.Kind.COLLAPSE, theme.t("Thu nhỏ", "Collapse"), v -> actions.onCollapse());
            addButton(Glyph.Kind.CLOSE, theme.t("Đóng", "Close"), v -> actions.onClose());
        } else {
            addButton(Glyph.Kind.EXPAND, theme.t("Mở rộng", "Expand"), v -> actions.onExpand());
            addButton(Glyph.Kind.COLLAPSE, theme.t("Thu nhỏ", "Collapse"), v -> actions.onCollapse());
        }
    }

    private void addButton(Glyph.Kind kind, String label, View.OnClickListener onClick) {
        ImageView b = new ImageView(context);
        b.setTag(kind);
        b.setImageDrawable(new Glyph(kind, WHITE));
        b.setBackground(circle());
        int pad = theme.dp(10);
        b.setPadding(pad, pad, pad, pad);
        b.setContentDescription(label);
        b.setOnClickListener(onClick);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(theme.dp(44), theme.dp(44));
        lp.leftMargin = theme.dp(6);
        buttons.addView(b, lp);
    }

    private void fit() {
        int coverBox = place(cover, coverWidth, coverHeight);
        int videoBox = place(video, videoWidth, videoHeight);
        placeCaption(away || state == EmbedContract.STATE_IDLE ? coverBox : videoBox);
    }

    /** Sizes [v], which sits in the middle of the stage, to a [w]x[h] picture; returns its width. */
    private int place(View v, int w, int h) {
        int[] box = StageBox.size(root.getWidth(), root.getHeight(), w, h);
        resize(v, box);
        return box[0];
    }

    /** Beside a video [width] wide when there is room, else over its foot on a shade. */
    private void placeCaption(int width) {
        int stage = root.getWidth();
        boolean beside = StageBox.captionBeside(stage, width);
        int free = (stage - width) / 2;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) caption.getLayoutParams();
        lp.width = beside ? free : LayoutParams.MATCH_PARENT;
        lp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        if (caption.getTag() != null && (Integer) caption.getTag() == lp.width) {
            return;
        }
        caption.setTag(lp.width);
        caption.setLayoutParams(lp);
        caption.setBackground(beside ? null : new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] {0x00000000, 0xB0000000}));
        text.setMaxLines(beside ? (isPanel ? 10 : 4) : 2);
    }

    // --- touch ---

    private void watchTouch() {
        GestureDetector detector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDown(MotionEvent e) {
                return true;
            }

            @Override
            public boolean onSingleTapUp(MotionEvent e) {
                if (away) {
                    actions.onCollapse();
                } else if (error == 0 && clip != null) {
                    actions.onTap();
                }
                return true;
            }

            @Override
            public void onLongPress(MotionEvent e) {
                if (!dragging) {
                    actions.onLongPress();
                }
            }

            @Override
            public boolean onScroll(MotionEvent down, MotionEvent move, float dx, float dy) {
                if (down == null || away || sliding || error != 0 || clip == null) {
                    return false;
                }
                dragging = true;
                drag(move.getY() - down.getY());
                return true;
            }

            @Override
            public boolean onFling(MotionEvent down, MotionEvent up, float vx, float vy) {
                if (dragging && Math.abs(vy) > theme.dp(FLING_DP) && Math.abs(vy) > Math.abs(vx)
                    && Math.signum(vy) == Math.signum(page.getTranslationY())) {
                    release(vy < 0 ? 1 : -1);
                    return true;
                }
                return false;
            }
        });
        root.setOnTouchListener((v, event) -> {
            detector.onTouchEvent(event);
            int action = event.getActionMasked();
            if (dragging && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) {
                float dy = page.getTranslationY();
                boolean far = action == MotionEvent.ACTION_UP && Math.abs(dy) > root.getHeight() * COMMIT_PART;
                release(far ? (dy < 0 ? 1 : -1) : 0);
            }
            return true;
        });
    }

    private Clip at(int step) {
        return step > 0 ? next : previous;
    }

    private void drag(float dy) {
        int step = dy < 0 ? 1 : -1;
        Clip target = at(step);
        if (target == null) {
            neighbour.setVisibility(View.GONE);
            neighbourStep = 0;
            page.setTranslationY(dy * END_RESISTANCE);
            return;
        }
        if (neighbourStep != step) {
            neighbourStep = step;
            place(neighbour, target.width, target.height);
            covers.load(target.cover, neighbour, bitmap -> place(neighbour, bitmap.getWidth(), bitmap.getHeight()));
            neighbour.setVisibility(View.VISIBLE);
        }
        page.setTranslationY(dy);
        neighbour.setTranslationY(dy + step * root.getHeight());
    }

    /** The finger left: slides on to the neighbour [step] away, or back for 0. */
    private void release(int step) {
        release(step, false);
    }

    private void release(int step, boolean auto) {
        dragging = false;
        sliding = true;
        int go = step != 0 && neighbourStep == step ? step : 0;
        int height = root.getHeight();
        if (neighbourStep != 0) {
            neighbour.animate().translationY(go == 0 ? neighbourStep * height : 0).setDuration(SLIDE_MS).start();
        }
        page.animate().translationY(-go * height).setDuration(SLIDE_MS).setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                page.animate().setListener(null);
                sliding = false;
                neighbourStep = 0;
                if (auto) {
                    actions.onAutoStep();
                } else if (go != 0) {
                    actions.onStep(go);
                } else if (step > 0 && next == null) {
                    actions.onStep(step);
                }
                page.setTranslationY(0);
                neighbour.setVisibility(View.GONE);
            }
        }).start();
    }

    // --- views ---

    private ImageView image() {
        ImageView v = new ImageView(context);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        return v;
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private TextView label(boolean bold) {
        TextView v = new TextView(context);
        v.setTextColor(WHITE);
        if (bold) {
            v.setTypeface(v.getTypeface(), android.graphics.Typeface.BOLD);
        }
        return v;
    }

    private void size(TextView v, float sp) {
        v.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.dp(sp));
    }

    private static GradientDrawable circle() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(BUTTON_BACKGROUND);
        return d;
    }

    private static FrameLayout.LayoutParams centred() {
        return new FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
    }

    private static void square(View v, int size) {
        resize(v, new int[] {size, size});
    }

    private static void resize(View v, int[] box) {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
        if (lp.width != box[0] || lp.height != box[1]) {
            lp.width = box[0];
            lp.height = box[1];
            v.setLayoutParams(lp);
        }
    }
}
