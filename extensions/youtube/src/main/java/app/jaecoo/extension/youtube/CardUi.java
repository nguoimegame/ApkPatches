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
import android.view.SurfaceView;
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
 * subscriptions) over a scrolling list, or the video playing in the card. JaecooApp draws the card
 * header and the expand button itself. Main thread only; lists load on a background thread.
 */
final class CardUi {

    interface Actions {
        void onPlay(String videoId);

        void onBackToList();

        void onLongPress();

        void onSignIn();
    }

    private static final String[] TABS = {Feed.HOME, Feed.SUBSCRIPTIONS};
    private static final int LOAD_MORE_BEFORE_END = 3;
    private static final long MESSAGE_MS = 3000;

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
    private final TextView refresh;
    private final ListView list;
    private final ProgressBar spinner;
    private final TextView message;
    private final FrameLayout playerPane;
    private final SurfaceView video;
    private final TextView back;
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
        LinearLayout tabs = new LinearLayout(context);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            TextView t = new TextView(context);
            t.setText(i == 0 ? theme.t("Trang chủ", "Home") : theme.t("Kênh đăng ký", "Subscriptions"));
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
            t.setPadding(theme.dp(10), theme.dp(4), theme.dp(10), theme.dp(4));
            t.setOnClickListener(v -> selectTab(index));
            t.setOnLongClickListener(longPress);
            tabViews[i] = t;
            tabs.addView(t);
        }
        View spacer = new View(context);
        tabs.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        refresh = new TextView(context);
        refresh.setText("⟳");
        refresh.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(18));
        refresh.setPadding(theme.dp(12), 0, theme.dp(8), 0);
        refresh.setContentDescription(theme.t("Làm mới", "Refresh"));
        refresh.setOnClickListener(v -> load(true));
        tabs.addView(refresh);
        listPane.addView(tabs);

        FrameLayout listFrame = new FrameLayout(context);
        list = new ListView(context);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> actions.onPlay(adapter.items.get(position).videoId));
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
        listFrame.addView(message, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        listPane.addView(listFrame, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.addView(listPane, new FrameLayout.LayoutParams(-1, -1));

        playerPane = new FrameLayout(context);
        playerPane.setBackgroundColor(Color.BLACK);
        video = new SurfaceView(context);
        playerPane.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        View touch = new View(context);
        touch.setOnLongClickListener(longPress);
        playerPane.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        back = new TextView(context);
        back.setText(theme.t("← Danh sách", "← List"));
        back.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(13));
        back.setTextColor(Color.WHITE);
        back.setPadding(theme.dp(10), theme.dp(6), theme.dp(10), theme.dp(6));
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(0x99000000);
        pill.setCornerRadius(theme.dp(14));
        back.setBackground(pill);
        back.setOnClickListener(v -> actions.onBackToList());
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        backLp.setMargins(theme.dp(6), theme.dp(6), 0, 0);
        playerPane.addView(back, backLp);
        playerPane.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) {
                main.post(() -> UiTheme.fit(video, videoW, videoH));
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

    SurfaceView videoView() {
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
        UiTheme.fit(video, w, h);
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
        }
        flash(text);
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

    private void flash(String text) {
        showMessage(text, null);
        main.postDelayed(() -> {
            if (text.contentEquals(message.getText())) {
                message.setVisibility(View.GONE);
            }
        }, MESSAGE_MS);
    }

    private void applyTheme() {
        root.setBackgroundColor(theme.background);
        refresh.setTextColor(theme.secondary);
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
            view.setPadding(theme.dp(4), theme.dp(5), theme.dp(4), theme.dp(5));
            view.setGravity(Gravity.CENTER_VERTICAL);
            thumb = new ImageView(context);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setClipToOutline(true);
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(0x33000000);
            shape.setCornerRadius(theme.dp(6));
            thumb.setBackground(shape);
            view.addView(thumb, new LinearLayout.LayoutParams(theme.dp(96), theme.dp(54)));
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
