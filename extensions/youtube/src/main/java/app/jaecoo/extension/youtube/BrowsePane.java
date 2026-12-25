package app.jaecoo.extension.youtube;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * The video lists of one surface: the tabs (suggestions for the playing video while there is one, home,
 * subscriptions, music), refresh, and the videos as rows (the card) or as a grid (the panel), with paging, sign-in and errors. Lists load on the loader thread both surfaces share. Main thread
 * only.
 */
final class BrowsePane {

    interface Listener {
        /** A video was tapped: [ids] is the whole list, [index] the tapped one. */
        void onPlay(List<String> ids, int index);

        void onSignIn();

        void onLongPress();

        /** A search suggestion was tapped. */
        void onSuggestionPick(String query);

        /** The videos suggested after [videoId] were read: next plays from what the list shows. */
        void onRelated(String videoId, List<String> ids);
    }

    /** Suggestions for the playing video: not a list of the account, see {@link Feed#related}. */
    private static final String RELATED = "related";
    private static final String[] TABS = {RELATED, Feed.HOME, Feed.SUBSCRIPTIONS, Feed.MUSIC};
    private static final int RELATED_TAB = 0;
    private static final int HOME_TAB = 1;
    private static final int LOAD_MORE_BEFORE_END = 4;
    private static final float GRID_CELL_DP = 220;
    private static final long MESSAGE_MS = 3000;
    /** Ask for suggestions once typing rests this long. */
    private static final long TYPING_PAUSE_MS = 150;
    /** A message with a failure code stays long enough to write the code down. */
    private static final long DETAIL_MESSAGE_MS = 10_000;

    private final Context context;
    private final Feed feed;
    private final ThumbLoader thumbs;
    private final ExecutorService loader;
    private final ExecutorService suggester;
    private final boolean grid;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private UiTheme theme;
    private final LinearLayout root;
    private final LinearLayout header;
    private final TextView[] tabViews = new TextView[TABS.length];
    private final HorizontalScrollView tabsScroll;
    private final ImageView refresh;
    private final GridView list;
    private final ProgressBar spinner;
    private final TextView message;
    private final SuggestDropdown dropdown;
    private final Adapter adapter = new Adapter();

    private int tab = HOME_TAB;
    /** The search shown instead of a tab's list, or null. */
    private String searchQuery;
    private String continuation;
    private String playingId;
    private boolean opened;
    private boolean loading;
    private int loadGeneration;
    /** What the host's focused search field holds; null while it has no focus. */
    private String suggestQuery;
    private List<String> suggested = Collections.emptyList();
    /** Also read by the suggester, to skip answers nobody waits for. */
    private volatile int suggestGeneration;

    BrowsePane(Context context, UiTheme theme, Feed feed, ThumbLoader thumbs, ExecutorService loader, ExecutorService suggester,
               boolean grid, Listener listener) {
        this.context = context;
        this.theme = theme;
        this.feed = feed;
        this.thumbs = thumbs;
        this.loader = loader;
        this.suggester = suggester;
        this.grid = grid;
        this.listener = listener;

        View.OnLongClickListener longPress = v -> {
            listener.onLongPress();
            return true;
        };
        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, theme.dp(grid ? 8 : 2));
        String[] tabNames = {theme.t("Gợi ý", "Suggested"), theme.t("Trang chủ", "Home"),
            theme.t("Kênh đăng ký", "Subscriptions"), theme.t("Âm nhạc", "Music")};
        LinearLayout tabs = new LinearLayout(context);
        for (int i = 0; i < TABS.length; i++) {
            final int index = i;
            TextView t = new TextView(context);
            t.setText(tabNames[i]);
            t.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(grid ? 16 : 14));
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(theme.dp(12), theme.dp(grid ? 8 : 5), theme.dp(12), theme.dp(grid ? 8 : 5));
            t.setOnClickListener(v -> {
                suggest(null);
                selectTab(index);
            });
            t.setOnLongClickListener(longPress);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // The selected tab has its own background; Android's focus box would look like a second one.
                t.setDefaultFocusHighlightEnabled(false);
            }
            tabViews[i] = t;
            LinearLayout.LayoutParams tabLp = new LinearLayout.LayoutParams(-2, -2);
            tabLp.setMarginEnd(theme.dp(4));
            tabs.addView(t, tabLp);
        }
        // On a narrow card the tabs scroll sideways, so refresh and the surface's buttons always fit.
        tabsScroll = new HorizontalScrollView(context);
        tabsScroll.setHorizontalScrollBarEnabled(false);
        tabsScroll.setHorizontalFadingEdgeEnabled(true);
        tabsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        tabsScroll.addView(tabs, new FrameLayout.LayoutParams(-2, -2));
        header.addView(tabsScroll, new LinearLayout.LayoutParams(0, -2, 1f));
        float iconDp = grid ? 44 : 32;
        refresh = theme.icon(context, Glyph.Kind.REFRESH, theme.secondary, 0, iconDp, theme.t("Làm mới", "Refresh"));
        refresh.setOnClickListener(v -> load(true));
        header.addView(refresh, new LinearLayout.LayoutParams(theme.dp(iconDp), theme.dp(iconDp)));
        root.addView(header);

        FrameLayout frame = new FrameLayout(context);
        list = new GridView(context);
        list.setNumColumns(grid ? 2 : 1);
        list.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        if (grid) {
            list.setHorizontalSpacing(theme.dp(12));
            list.setVerticalSpacing(theme.dp(12));
            list.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (r - l != or - ol) {
                    main.post(() -> list.setNumColumns(
                        PanelControls.gridColumns(list.getWidth(), this.theme.dp(GRID_CELL_DP))));
                }
            });
        }
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> listener.onPlay(adapter.ids(), position));
        list.setOnItemLongClickListener((parent, view, position, id) -> {
            listener.onLongPress();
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
        frame.addView(list, new FrameLayout.LayoutParams(-1, -1));
        spinner = new ProgressBar(context, null, android.R.attr.progressBarStyleSmall);
        spinner.setVisibility(View.GONE);
        frame.addView(spinner, new FrameLayout.LayoutParams(theme.dp(20), theme.dp(20), Gravity.TOP | Gravity.END));
        message = new TextView(context);
        message.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
        message.setGravity(Gravity.CENTER);
        message.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
        message.setVisibility(View.GONE);
        frame.addView(message, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        dropdown = new SuggestDropdown(context, grid, listener::onSuggestionPick);
        frame.addView(dropdown.view(), new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        root.addView(frame, new LinearLayout.LayoutParams(-1, 0, 1f));
        styleTabs();
    }

    View view() {
        return root;
    }

    /** The row of tabs and refresh: the surface adds its own buttons after them. */
    LinearLayout header() {
        return header;
    }

    /** Loads the selected list the first time the pane shows; later calls keep it and its scroll. */
    void open() {
        if (!opened) {
            selectTab(tab);
        }
    }

    /**
     * Marks the video that is playing. The suggestions follow it; without a video their tab goes away, and the list
     * under it back to home.
     */
    void setPlaying(String videoId) {
        if (TextUtils.equals(playingId, videoId)) {
            return;
        }
        playingId = videoId;
        if (tab == RELATED_TAB && searchQuery == null) {
            selectTab(videoId == null ? HOME_TAB : RELATED_TAB);
        } else {
            styleTabs();
            adapter.notifyDataSetChanged();
        }
    }

    /** From the player to the list: what to watch after the video [videoId] that goes on playing. */
    void showRelated(String videoId) {
        if (videoId == null) {
            return;
        }
        suggest(null);
        playingId = videoId;
        selectTab(RELATED_TAB);
        tabsScroll.scrollTo(0, 0);
    }

    /** A playback error: a short message over the list. */
    void showError(int code) {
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

    void setTheme(UiTheme newTheme) {
        theme = newTheme;
        ((Glyph) refresh.getDrawable()).setColor(theme.secondary);
        styleTabs();
        adapter.notifyDataSetChanged();
        if (dropdown.isShown()) {
            showSuggestions(suggested);
        }
    }

    /** Drops whatever is still loading; the loader thread belongs to the service. */
    void release() {
        loadGeneration++;
        suggestGeneration++;
    }

    /**
     * Drops what YouTube offers for the typed [query] down over the list: the account's search history while it is
     * empty. null takes it away. What is on screen stays until the answer for the new text arrives; without any
     * (or network, or account) nothing shows.
     */
    void suggest(String query) {
        if (TextUtils.equals(query, suggestQuery)) {
            return;
        }
        suggestQuery = query;
        final int gen = ++suggestGeneration;
        if (query == null) {
            dropdown.hide();
            suggested = Collections.emptyList();
            return;
        }
        if (query.isEmpty()) {
            showSuggestions(feed.lastSearchHistory());
        }
        main.postDelayed(() -> {
            if (gen == suggestGeneration) {
                loadSuggestions(query, gen);
            }
        }, query.isEmpty() ? 0 : TYPING_PAUSE_MS);
    }

    private void loadSuggestions(String query, int gen) {
        suggester.execute(() -> {
            if (gen != suggestGeneration) {
                return;
            }
            List<String> terms;
            try {
                terms = query.isEmpty() ? feed.searchHistory() : feed.suggestions(query);
            } catch (Throwable t) {
                // The list underneath reports sign-in and network errors; never kill the thread.
                Log.i(Embed.TAG, "suggestions failed: "
                    + (t instanceof FeedError ? "code=" + ((FeedError) t).code : t.getClass().getSimpleName()));
                terms = feed.historyMatching(query);
            }
            final List<String> found = terms;
            main.post(() -> {
                if (gen == suggestGeneration) {
                    showSuggestions(found);
                }
            });
        });
    }

    private void showSuggestions(List<String> terms) {
        suggested = terms;
        dropdown.show(theme, terms, feed.lastSearchHistory());
    }

    /** Shows the results of [query] instead of the tabs' lists; an empty query goes back to the selected tab. */
    void search(String query) {
        String q = query == null ? "" : query.trim();
        opened = true;
        if (q.isEmpty()) {
            if (searchQuery != null) {
                selectTab(tab);
            }
            return;
        }
        suggest(null);
        searchQuery = q;
        styleTabs();
        adapter.set(new ArrayList<>());
        continuation = null;
        toTop();
        message.setVisibility(View.GONE);
        load(true);
    }

    private void selectTab(int index) {
        opened = true;
        searchQuery = null;
        tab = index == RELATED_TAB && playingId == null ? HOME_TAB : index;
        styleTabs();
        FeedPage cached = tab == RELATED_TAB ? feed.cachedRelated(playingId) : feed.cached(TABS[tab]);
        adapter.set(cached == null ? new ArrayList<>() : cached.videos);
        continuation = cached == null ? null : cached.continuation;
        toTop();
        message.setVisibility(View.GONE);
        load(false);
    }

    /**
     * The next layout starts at the first video. setSelection(0) is lost when the videos change once more before that
     * layout (a kept answer, or a hidden list): the grid then restores the old list's scroll.
     */
    private void toTop() {
        list.setAdapter(adapter);
    }

    private void load(boolean force) {
        final int gen = ++loadGeneration;
        final String browseId = TABS[tab];
        final String query = searchQuery;
        final String relatedTo = query == null && tab == RELATED_TAB ? playingId : null;
        loading = true;
        spinner.setVisibility(View.VISIBLE);
        loader.execute(() -> {
            try {
                FeedPage page = query != null ? feed.search(query)
                    : relatedTo != null ? feed.related(relatedTo, force) : feed.load(browseId, force);
                main.post(() -> {
                    if (gen != loadGeneration) {
                        return;
                    }
                    loaded();
                    adapter.set(page.videos);
                    if (message.isClickable()) {
                        // "Tap to retry" or "sign in" is done with; a playback error over the list stays its time.
                        message.setVisibility(View.GONE);
                    }
                    continuation = page.continuation;
                    if (relatedTo != null) {
                        listener.onRelated(relatedTo, adapter.ids());
                    }
                    if (page.videos.isEmpty()) {
                        showMessage(theme.t("Không có video", "No videos"), null);
                    }
                });
            } catch (FeedError e) {
                Log.i(Embed.TAG, "list " + browseId + " failed code=" + e.code
                    + (e.getCause() == null ? "" : " cause=" + e.getCause().getClass().getSimpleName()));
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
        final boolean searching = searchQuery != null;
        loading = true;
        spinner.setVisibility(View.VISIBLE);
        loader.execute(() -> {
            try {
                FeedPage page = searching ? feed.moreSearch(token) : feed.more(token);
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
            showMessage(theme.t("Đăng nhập YouTube", "Sign in to YouTube"), v -> listener.onSignIn());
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

    private void styleTabs() {
        for (int i = 0; i < tabViews.length; i++) {
            boolean selected = searchQuery == null && i == tab;
            TextView t = tabViews[i];
            t.setVisibility(i == RELATED_TAB && playingId == null ? View.GONE : View.VISIBLE);
            t.setTextColor(selected ? theme.text : theme.secondary);
            t.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            t.setBackground(selected ? rounded((theme.text & 0x00FFFFFF) | 0x22000000, 12) : null);
        }
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(theme.dp(radiusDp));
        return d;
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
            Cell cell = convertView == null ? new Cell() : (Cell) convertView.getTag();
            FeedVideo v = items.get(position);
            boolean playing = v.videoId.equals(playingId);
            cell.title.setText(v.title);
            cell.title.setTextColor(playing ? theme.accent : theme.text);
            cell.meta.setText(TextUtils.isEmpty(v.published) ? v.channel : v.channel + " · " + v.published);
            cell.meta.setTextColor(theme.secondary);
            cell.length.setText(v.length);
            cell.length.setVisibility(TextUtils.isEmpty(v.length) ? View.GONE : View.VISIBLE);
            cell.view.setBackground(playing ? rounded((theme.accent & 0x00FFFFFF) | 0x26000000, 8) : null);
            thumbs.load(v.thumbUrl, cell.thumb);
            return cell.view;
        }
    }

    /** A 16:9 box as wide as the grid's column. */
    private static final class WideFrame extends FrameLayout {
        WideFrame(Context context) {
            super(context);
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            int height = MeasureSpec.getSize(widthSpec) * 9 / 16;
            super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }

    private final class Cell {
        final LinearLayout view;
        final ImageView thumb;
        final TextView length;
        final TextView title;
        final TextView meta;

        Cell() {
            view = new LinearLayout(context);
            view.setOrientation(grid ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            int side = theme.dp(grid ? 4 : 0);
            int edge = theme.dp(grid ? 4 : 5);
            view.setPadding(side, edge, side, edge);
            view.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout box = grid ? new WideFrame(context) : new FrameLayout(context);
            thumb = new ImageView(context);
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setClipToOutline(true);
            thumb.setBackground(rounded(0x33000000, 6));
            box.addView(thumb, new FrameLayout.LayoutParams(-1, -1));
            length = new TextView(context);
            length.setTextColor(0xFFFFFFFF);
            length.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(11));
            length.setPadding(theme.dp(4), theme.dp(1), theme.dp(4), theme.dp(1));
            length.setBackground(rounded(0xCC000000, 4));
            FrameLayout.LayoutParams lengthLp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
            lengthLp.setMargins(0, 0, theme.dp(4), theme.dp(4));
            box.addView(length, lengthLp);
            view.addView(box, grid ? new LinearLayout.LayoutParams(-1, -2)
                : new LinearLayout.LayoutParams(theme.dp(112), theme.dp(63)));
            LinearLayout texts = new LinearLayout(context);
            texts.setOrientation(LinearLayout.VERTICAL);
            texts.setPadding(theme.dp(grid ? 0 : 10), theme.dp(grid ? 6 : 0), 0, 0);
            title = new TextView(context);
            title.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(14));
            title.setMaxLines(2);
            if (grid) {
                // Every cell of a grid row has the same height.
                title.setMinLines(2);
            }
            title.setEllipsize(TextUtils.TruncateAt.END);
            meta = new TextView(context);
            meta.setTextSize(TypedValue.COMPLEX_UNIT_PX, theme.sp(12));
            meta.setSingleLine(true);
            meta.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            texts.addView(meta);
            view.addView(texts, grid ? new LinearLayout.LayoutParams(-1, -2) : new LinearLayout.LayoutParams(0, -2, 1f));
            view.setTag(this);
        }
    }
}
