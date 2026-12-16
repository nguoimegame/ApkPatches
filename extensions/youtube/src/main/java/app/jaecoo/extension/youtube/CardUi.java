package app.jaecoo.extension.youtube;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The card's content, drawn in YouTube's process for JaecooApp's JLauncher card: two tabs (home,
 * subscriptions) over a scrolling list, or the video playing in the card and filling it. The whole
 * card is ours (contract v2): the expand button (collapse while the panel is open) is here too.
 * Main thread only; lists load on a background thread.
 */
final class CardUi {

    interface Actions {
        /** A video of the list was tapped: [ids] is the whole list, [index] the tapped one. */
        void onPlay(List<String> ids, int index);

        void onPrevious();

        void onNext();

        void onBackToList();

        void onLongPress();

        void onSignIn();

        void onExpand();

        void onCollapse();

        void onSplit();
    }

    private static final String[] TABS = {Feed.HOME, Feed.SUBSCRIPTIONS};
    private static final int LOAD_MORE_BEFORE_END = 3;
    private static final long MESSAGE_MS = 3000;
    /** A message with a failure code stays long enough to write the code down. */
    private static final long DETAIL_MESSAGE_MS = 10_000;

    private final Context context;
    private final Feed feed;
    private final Actions actions;
    private final ThumbLoader thumbs;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newSingleThreadExecutor(r -> new Thread(r, "yt-embed-feed"));

    private UiTheme theme;
    private final FrameLayout root;
    private final LinearLayout listPane;
    private final TextView[] tabViews = new TextView[TABS.length];
    private final ImageView refresh;
    private final ImageView split;
    private final ImageView expand;
    private final ImageView playerSplit;
    private final ImageView playerExpand;
    private boolean panelOpen;
    private final ListView list;
    private final ProgressBar spinner;
    private final TextView message;
    private final FrameLayout playerPane;
    private final TextureView video;
    private final ImageView back;
    private final ImageView previous;
    private final ImageView next;
    private final Adapter adapter = new Adapter();

    private int tab;
    private String continuation;
    private boolean loading;
    private int loadGeneration;
    private int videoW;
    private int videoH;

    CardUi(Context context, UiTheme theme, Feed feed, ThumbLoader thumbs, Actions actions) {
        this.context = context;
        this.theme = theme;
        this.feed = feed;
        this.thumbs = thumbs;
        this.actions = actions;

        root = new FrameLayout(context);
        View.OnLongClickListener longPress = v -> {
            actions.onLongPress();
            return true;
        };

        listPane = new LinearLayout(context);
        listPane.setOrientation(LinearLayout.VERTICAL);
        // The list keeps off the card's edge; the playing video fills it to the round corners.
        listPane.setPadding(theme.dp(10), theme.dp(8), theme.dp(10), 0);
        LinearLayout tabs = new LinearLayout(context);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setPadding(0, 0, 0, theme.dp(2));
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            TextView t = new TextView(context);
            t.setText(i == 0 ? theme.t("Trang chủ", "Home") : theme.t("Kênh đăng ký", "Subscriptions"));
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
            t.setPadding(theme.dp(12), theme.dp(5), theme.dp(12), theme.dp(5));
            t.setOnClickListener(v -> selectTab(index));
            t.setOnLongClickListener(longPress);
            tabViews[i] = t;
            LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(-2, -2);
            tabLp.setMarginEnd(theme.dp(4));
            tabs.addView(t, tabLp);
        }
        View spacer = new View(context);
        tabs.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        refresh = theme.icon(context, Glyph.Kind.REFRESH, theme.secondary, 0, 32, theme.t("Làm mới", "Refresh"));
        refresh.setOnClickListener(v -> load(true));
        tabs.addView(refresh, new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32)));
        split = theme.icon(context, Glyph.Kind.SPLIT, theme.text, 0, 32, theme.t("Chia đôi màn hình", "Split screen"));
        split.setOnClickListener(v -> actions.onSplit());
        LinearLayout.LayoutParams splitLp = new LinearLayout.LayoutParams(theme.dp(32), theme.dp(32));
        splitLp.setMarginStart(theme.dp(4));
        tabs.addView(split, splitLp);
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
        tabs.addView(expand, expandLp);
        listPane.addView(tabs);

        FrameLayout listFrame = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> actions.onPlay(adapter.ids(), position));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            actions.onLongPress();
            return true;
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}

            @Override
            public void onScroll(AbsListView view, int first, int visible, int total) {
                if (total > 0 && first + visible >= total - LOAD_MORE_BEFORE_END) {
                    loadMore();
                }
            }
        });
        listFrame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        spinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        listFrame.addView(spinner, new FrameLayout.LayoutParams(theme.dp(20), theme.dp(20), Gravity.TOP | Gravity.END));
        message = new TextView(context);
        message.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
        message.setGravity(Gravity.CENTER);
        message.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        listFrame.addView(message, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        listPane.addView(listFrame, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(listPane, new FrameLayout.LayoutParams(-1, -1));

        playerPane = new FrameLayout(context);
        playerPane.setBackgroundColor(Color.BLACK);
        video = new TextureView(context);
        playerPane.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(context);
        touch.setOnLongClickListener(longPress);
        playerPane.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        back = theme.icon(context, Glyph.Kind.BACK, Color.WHITE, 0x80000000, 34, theme.t("Danh sách", "List"));
        back.setOnClickListener(v -> actions.onBackToList());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(theme.dp(34), theme.dp(34), Gravity.TOP | Gravity.START);
        backLp.setMargins(theme.dp(6), theme.dp(6), 0, 0);
        playerPane.addView(back, backLp);
        playerSplit = theme.icon(context, Glyph.Kind.SPLIT, Color.WHITE, 0x80000000, 34,
            theme.t("Chia đôi màn hình", "Split screen"));
        playerSplit.setOnClickListener(v -> actions.onSplit());
        FrameLayout.LayoutParams splitPlayerLp = new FrameLayout.LayoutParams(theme.dp(34), theme.dp(34), Gravity.TOP | Gravity.END);
        splitPlayerLp.setMargins(0, theme.dp(6), theme.dp(46), 0);
        playerPane.addView(playerSplit, splitPlayerLp);
        playerExpand = theme.icon(context, Glyph.Kind.EXPAND, Color.WHITE, 0x80000000, 34, theme.t("Mở rộng", "Expand"));
        playerExpand.setOnClickListener(v -> actions.onExpand());
        FrameLayout.LayoutParams expandPlayerLp = new FrameLayout.LayoutParams(theme.dp(34), theme.dp(34), Gravity.TOP | Gravity.END);
        expandPlayerLp.setMargins(0, theme.dp(6), theme.dp(6), 0);
        playerPane.addView(playerExpand, expandPlayerLp);
        previous = theme.icon(context, Glyph.Kind.PREVIOUS, Color.WHITE, 0x80000000, 34,
            theme.t("Video trước", "Previous video"));
        previous.setOnClickListener(v -> actions.onPrevious());
        FrameLayout.LayoutParams previousLp = new FrameLayout.LayoutParams(theme.dp(34), theme.dp(34), Gravity.BOTTOM | Gravity.START);
        previousLp.setMargins(theme.dp(6), 0, 0, theme.dp(6));
        playerPane.addView(previous, previousLp);
        next = theme.icon(context, Glyph.Kind.NEXT, Color.WHITE, 0x80000000, 34,
            theme.t("Video tiếp theo", "Next video"));
        next.setOnClickListener(v -> actions.onNext());
        FrameLayout.LayoutParams nextLp = new FrameLayout.LayoutParams(theme.dp(34), theme.dp(34), Gravity.BOTTOM | Gravity.END);
        nextLp.setMargins(0, 0, theme.dp(6), theme.dp(6));
        playerPane.addView(next, nextLp);
        setQueue(false, false);
        playerPane.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> UiTheme.cover(video, videoW, videoH));
            }
        });
        root.addView(playerPane, new FrameLayout.LayoutParams(-1, -1));

        applyTheme();
        showList();
        selectTab(0);
    }

    View root() {
        return root;
    }

    TextureView videoView() {
        return video;
    }

    /** The tap on the playing video: toggles pause. */
    void setOnVideoTap(View.OnClickListener tap) {
        playerPane.getChildAt(1).setOnClickListener(tap);
    }

    void setTheme(UiTheme newTheme) {
        theme = newTheme;
        applyTheme();
    }

    void showList() {
        playerPane.setVisibility(View.GONE);
        listPane.setVisibility(View.VISIBLE);
    }

    void showPlayer() {
        listPane.setVisibility(View.GONE);
        playerPane.setVisibility(View.VISIBLE);
    }

    void onVideoSize(int w, int h) {
        videoW = w;
        videoH = h;
        UiTheme.cover(video, w, h);
    }

    /** Shows the previous and next buttons only where the queue has a video to go to. */
    void setQueue(boolean hasPrevious, boolean hasNext) {
        previous.setVisibility(hasPrevious ? View.VISIBLE : View.GONE);
        next.setVisibility(hasNext ? View.VISIBLE : View.GONE);
    }

    /** While the panel is open the expand button collapses it. */
    void setPanelOpen(boolean open) {
        panelOpen = open;
        ((Glyph) expand.getDrawable()).setKind(open ? Glyph.Kind.COLLAPSE : Glyph.Kind.EXPAND);
        expand.setContentDescription(open ? theme.t("Thu nhỏ", "Collapse") : theme.t("Mở rộng", "Expand"));
    }

    /** A playback error: a short message over the list. */
    void showError(int code) {
        showList();
        String text;
        if (code == EmbedContract.ERROR_UNSUPPORTED_BUILD) {
            text = theme.t("Bản YouTube này chưa hỗ trợ", "This YouTube version is not supported");
        } else if (code == EmbedContract.ERROR_NOT_SIGNED_IN) {
            text = theme.t("Đăng nhập YouTube", "Sign in to YouTube");
        } else {
            text = theme.t("Video này không phát được", "This video can't be played");
            if (PlaybackFailure.isDetail(code)) {
                text += " (" + code + ")";
            }
        }
        flash(text, PlaybackFailure.isDetail(code) ? DETAIL_MESSAGE_MS : MESSAGE_MS);
    }

    void release() {
        loadGeneration++;
        loader.shutdownNow();
    }

    private void selectTab(int index) {
        tab = index;
        for (int i = 0; i < tabViews.length; i++) {
            styleTab(tabViews[i], i == index);
        }
        FeedPage cached = feed.cached(TABS[index]);
        adapter.set(cached == null ? new ArrayList<>() : cached.videos);
        continuation = cached == null ? null : cached.continuation;
        list.setSelection(0);
        message.setVisibility(View.GONE);
        load(false);
    }

    private void load(boolean force) {
        final int gen = ++loadGeneration;
        final String browseId = TABS[tab];
        loading = true;
        spinner.setVisibility(View.VISIBLE);
        loader.execute(() -> {
            try {
                FeedPage page = feed.load(browseId, force);
                main.post(() -> {
                    if (gen != loadGeneration) {
                        return;
                    }
                    loaded();
                    adapter.set(page.videos);
                    continuation = page.continuation;
                    if (page.videos.isEmpty()) {
                        showMessage(theme.t("Không có video", "No videos"), null);
                    }
                });
            } catch (FeedError e) {
                Log.i(Embed.TAG, "list " + browseId + " failed code=" + e.code);
                main.post(() -> {
                    if (gen == loadGeneration) {
                        loaded();
                        failed(e.code);
                    }
                });
            } catch (Throwable t) {
                // Never let the loader thread kill YouTube.
                Log.w(Embed.TAG, "list " + browseId + " failed: " + t.getClass().getSimpleName());
                main.post(() -> {
                    if (gen == loadGeneration) {
                        loaded();
                        failed(EmbedContract.ERROR_NETWORK);
                    }
                });
            }
        });
    }

    private void loadMore() {
        if (loading || continuation == null) {
            return;
        }
        final int gen = ++loadGeneration;
        final String token = continuation;
        loading = true;
        spinner.setVisibility(View.VISIBLE);
        loader.execute(() -> {
            try {
                FeedPage page = feed.more(token);
                main.post(() -> {
                    if (gen == loadGeneration) {
                        loaded();
                        adapter.append(page.videos);
                        continuation = page.continuation;
                    }
                });
            } catch (Throwable t) {
                // A FeedError or anything unexpected: stop paging, never kill YouTube.
                main.post(() -> {
                    if (gen == loadGeneration) {
                        loaded();
                        continuation = null;
                    }
                });
            }
        });
    }

    private void loaded() {
        loading = false;
        spinner.setVisibility(View.GONE);
    }

    private void failed(int code) {
        if (code == EmbedContract.ERROR_NOT_SIGNED_IN) {
            adapter.set(new ArrayList<>());
            showMessage(theme.t("Đăng nhập YouTube", "Sign in to YouTube"), v -> actions.onSignIn());
        } else {
            showMessage(theme.t("Không tải được, chạm để thử lại", "Couldn't load, tap to retry"), v -> load(true));
        }
    }

    private void showMessage(String text, View.OnClickListener tap) {
        message.setText(text);
        message.setOnClickListener(tap);
        message.setClickable(tap != null);
        message.setTextColor(tap != null ? theme.accent : theme.secondary);
        message.setVisibility(View.VISIBLE);
    }

    private void flash(String text, long ms) {
        showMessage(text, null);
        main.postDelayed(() -> {
            if (text.contentEquals(message.getText())) {
                message.setVisibility(View.GONE);
            }
        }, ms);
    }

    private void applyTheme() {
        root.setBackgroundColor(theme.background);
        theme.round(root);
        ((Glyph) refresh.getDrawable()).setColor(theme.secondary);
        ((Glyph) split.getDrawable()).setColor(theme.text);
        ((Glyph) expand.getDrawable()).setColor(theme.text);
        for (int i = 0; i < tabViews.length; i++) {
            styleTab(tabViews[i], i == tab);
        }
        adapter.notifyDataSetChanged();
    }

    private void styleTab(TextView t, boolean selected) {
        t.setTextColor(selected ? theme.text : theme.secondary);
        t.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
        if (selected) {
            GradientDrawable bg = new GradientDrawable();
            bg.setColor((theme.text & 0x00FFFFFF) | 0x22000000);
            bg.setCornerRadius(theme.dp(12));
            t.setBackground(bg);
        } else {
            t.setBackground(null);
        }
    }

    private final class Adapter extends BaseAdapter {
        final List<FeedVideo> items = new ArrayList<>();

        List<String> ids() {
            List<String> out = new ArrayList<>(items.size());
            for (FeedVideo v : items) {
                out.add(v.videoId);
            }
            return out;
        }

        void set(List<FeedVideo> videos) {
            items.clear();
            items.addAll(videos);
            notifyDataSetChanged();
        }

        void append(List<FeedVideo> videos) {
            items.addAll(videos);
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Row row = convertView == null ? new Row() : (Row) convertView.getTag();
            FeedVideo v = items.get(position);
            row.title.setText(v.title);
            row.title.setTextColor(theme.text);
            String meta = v.channel + " · " + v.length;
            row.meta.setText(TextUtils.isEmpty(v.published) ? meta : meta + " · " + v.published);
            row.meta.setTextColor(theme.secondary);
            thumbs.load(v.thumbUrl, row.thumb);
            return row.view;
        }
    }

    private final class Row {
        final LinearLayout view;
        final ImageView thumb;
        final TextView title;
        final TextView meta;

        Row() {
            view = new LinearLayout(context);
            view.setOrientation(LinearLayout.HORIZONTAL);
            view.setPadding(0, theme.dp(5), 0, theme.dp(5));
            view.setGravity(Gravity.CENTER_VERTICAL);
            thumb = new ImageView(context);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setClipToOutline(true);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0x33000000);
            shape.setCornerRadius(theme.dp(6));
            thumb.setBackground(shape);
            view.addView(thumb, new LinearLayout.LayoutParams(theme.dp(112), theme.dp(63)));
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(theme.dp(10), 0, 0, 0);
            title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            meta = new TextView(context);
            meta.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(12));
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            texts.addView(meta);
            view.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
            view.setTag(this);
        }
    }
}
