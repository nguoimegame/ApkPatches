package app.jaecoo.extension.youtube;

import android.annotation.TargetApi;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.RemoteException;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.TextureView;
import app.jaecoo.youtube.IYouTubeEmbed;
import app.jaecoo.youtube.IYouTubeEmbedCallback;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The YouTube card of JaecooApp's JLauncher, served from inside the patched YouTube: the card (list
 * or small player) and the panel (large player) are two SurfaceControlViewHosts, sharing one
 * {@link Playback}; {@link VideoRoute} decides which one draws the video. Only JaecooApp may call
 * ({@link CallerGate}). Contract: ../JaecooApp/docs/youtube-embed-contract.md. Nothing here may
 * crash YouTube: every Binder call catches everything.
 */
@TargetApi(Build.VERSION_CODES.R)
public final class YouTubeEmbedService extends Service {

    private static final long MAIN_TIMEOUT_MS = 5000;
    private static final int MAX_QUERY = 200;
    private static final int THUMB_CACHE_BYTES = 16 * 1024 * 1024;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Main thread only: no attach may start the player again after onDestroy. */
    private boolean destroyed;
    private final VideoRoute route = new VideoRoute();

    private Playback playback;
    private MediaKeys keys;
    private Feed feed;
    /** The video whose suggestions were asked for last; null without a video. */
    private String relatedTo;
    private ThumbLoader thumbs;
    /** One thread for both surfaces' lists, so they never write the list cache at once. */
    private ExecutorService loader;
    /** Search suggestions follow the typing: they must not wait for a list to load. */
    private ExecutorService suggester;
    private IYouTubeEmbedCallback callback;
    private IBinder.DeathRecipient death;

    private SurfaceControlViewHost cardHost;
    private CardUi card;
    private SurfaceControlViewHost panelHost;
    private PanelUi panel;

    private final IYouTubeEmbed.Stub binder = new IYouTubeEmbed.Stub() {
        @Override
        public int apiVersion() {
            return EmbedContract.API_VERSION;
        }

        @Override
        public Bundle attach(int surface, IBinder hostToken, int displayId, int width, int height, Bundle hostConfig,
                             IYouTubeEmbedCallback cb) {
            if (!CallerGate.allowed(YouTubeEmbedService.this)) {
                return new Bundle();
            }
            Bundle out = onMain(() -> doAttach(surface, hostToken, displayId, width, height, hostConfig, cb));
            return out == null ? new Bundle() : out;
        }

        @Override
        public void relayout(int surface, int width, int height, Bundle hostConfig) {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> doRelayout(surface, width, height, hostConfig));
            }
        }

        @Override
        public void detach(int surface) {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> doDetach(surface));
            }
        }

        @Override
        public void setPanelOpen(boolean open) {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> {
                    route.panelOpen(open);
                    if (card != null) {
                        card.setPanelOpen(open);
                    }
                    applyRoute();
                });
            }
        }

        @Override
        public void stop() {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> {
                    if (playback != null) {
                        playback.stop();
                    }
                });
            }
        }

        @Override
        public void pause() {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> {
                    route.hostPaused(true);
                    if (playback != null) {
                        playback.pause();
                    }
                    syncKeys();
                });
            }
        }

        @Override
        public void setAudioOnly(boolean enabled) {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> {
                    route.audioOnly(enabled);
                    applyRoute();
                });
            }
        }

        @Override
        public void search(String query) {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> doSearch(query));
            }
        }

        @Override
        public void showSearchSuggestions(String query) {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> doSuggest(query));
            }
        }

        @Override
        public void togglePlayPause() {
            if (CallerGate.allowed(YouTubeEmbedService.this)) {
                post(() -> {
                    if (playback != null) {
                        playback.toggle();
                    }
                });
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public boolean onUnbind(Intent intent) {
        post(this::releaseAll);
        return false;
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        releaseAll();
        super.onDestroy();
    }

    // --- main thread ---

    private Bundle doAttach(int surface, IBinder hostToken, int displayId, int width, int height, Bundle config,
                            IYouTubeEmbedCallback cb) {
        if (destroyed) {
            return null;
        }
        setCallback(cb);
        ensureCore();
        feed.setLanguage(UiTheme.languageTag(config));
        releaseSurface(surface);
        DisplayManager dm = getSystemService(DisplayManager.class);
        Display display = dm.getDisplay(displayId);
        if (display == null) {
            display = dm.getDisplay(Display.DEFAULT_DISPLAY);
        }
        Context ui = displayContext(display);
        UiTheme theme = UiTheme.from(config, ui.getResources().getDisplayMetrics().density);
        SurfaceControlViewHost host = new SurfaceControlViewHost(ui, display, hostToken);
        if (surface == EmbedContract.SURFACE_PANEL) {
            panel = new PanelUi(ui, theme, feed, thumbs, loader, suggester, playback, panelActions());
            host.setView(panel.root(), width, height);
            panelHost = host;
            panel.setTicking(true);
        } else {
            card = new CardUi(ui, theme, feed, thumbs, loader, suggester, playback, cardActions());
            card.setPanelOpen(route.isPanelOpen());
            card.setRowDrag(rowDrag(config));
            host.setView(card.root(), width, height);
            cardHost = host;
        }
        route.attached(surface);
        route.hostPaused(false);
        applyRoute();
        Log.i(Embed.TAG, "attached surface=" + surface + " " + width + "x" + height);
        Bundle out = new Bundle();
        out.putParcelable(EmbedContract.KEY_SURFACE_PACKAGE, host.getSurfacePackage());
        return out;
    }

    private void doRelayout(int surface, int width, int height, Bundle config) {
        // JaecooApp lays a surface out again when it comes back on screen.
        route.hostPaused(false);
        syncKeys();
        if (feed != null && config != null) {
            feed.setLanguage(UiTheme.languageTag(config));
        }
        if (surface == EmbedContract.SURFACE_PANEL) {
            if (panelHost != null) {
                panelHost.relayout(width, height);
            }
            if (panel != null && config != null) {
                panel.setTheme(UiTheme.from(config, panel.root().getResources().getDisplayMetrics().density));
            }
        } else if (cardHost != null) {
            cardHost.relayout(width, height);
            if (card != null && config != null) {
                card.setRowDrag(rowDrag(config));
                card.setTheme(UiTheme.from(config, card.root().getResources().getDisplayMetrics().density));
            }
        }
    }

    private static boolean rowDrag(Bundle config) {
        return config != null && config.getBoolean(EmbedContract.CONFIG_ROW_DRAG, false);
    }

    private static String cut(String query) {
        return query.length() > MAX_QUERY ? query.substring(0, MAX_QUERY) : query;
    }

    private void doSearch(String query) {
        String q = query == null ? "" : cut(query.trim());
        if (panel != null) {
            panel.search(q);
        }
        if (card != null) {
            card.search(q);
        }
        if (!q.isEmpty()) {
            // The card shows the results, not the video playing in it.
            route.browse(true);
            applyRoute();
        }
    }

    /** On the surface the search field sits over: the open panel, else the card. */
    private void doSuggest(String query) {
        String q = query == null ? null : cut(query.trim());
        boolean onPanel = panel != null && route.isPanelOpen();
        if (panel != null) {
            panel.suggest(onPanel ? q : null);
        }
        if (card != null) {
            card.suggest(onPanel ? null : q);
        }
    }

    private void pickSuggestion(String query) {
        doSearch(query);
        tellHost(cb -> cb.onSearchPicked(query));
    }

    private void doDetach(int surface) {
        releaseSurface(surface);
        route.detached(surface);
        applyRoute();
    }

    private void releaseSurface(int surface) {
        if (surface == EmbedContract.SURFACE_PANEL) {
            if (panel != null) {
                panel.release();
            }
            if (panelHost != null) {
                panelHost.release();
            }
            panelHost = null;
            panel = null;
        } else {
            if (card != null) {
                card.release();
            }
            if (cardHost != null) {
                cardHost.release();
            }
            cardHost = null;
            card = null;
        }
    }

    /** Puts the video on the surface the route names, and the card on its list or player. */
    private void applyRoute() {
        if (playback == null) {
            return;
        }
        int target = route.target();
        TextureView view = null;
        if (target == EmbedContract.SURFACE_PANEL && panel != null) {
            view = panel.videoView();
        } else if (target == EmbedContract.SURFACE_CARD && card != null) {
            view = card.videoView();
        }
        playback.setVideoView(view);
        if (route.shouldPause()) {
            playback.pause();
        }
        if (card != null) {
            card.setQueue(playback.hasPrevious(), playback.hasNext());
            if (route.cardShowsList()) {
                card.showList(route.cardNowPlaying());
            } else {
                card.showPlayer();
            }
        }
        if (panel != null) {
            panel.update();
        }
        syncKeys();
    }

    private void syncKeys() {
        if (keys != null) {
            keys.update(route.mediaKeys());
        }
    }

    private CardUi.Actions cardActions() {
        return new CardUi.Actions() {
            @Override
            public void onPlay(List<String> ids, int index) {
                route.browse(false);
                playback.play(ids, index);
                applyRoute();
            }

            @Override
            public void onBackToList() {
                route.browse(true);
                applyRoute();
            }

            @Override
            public void onBackToPlayer() {
                route.browse(false);
                applyRoute();
            }

            @Override
            public void onLongPress() {
                tellHost(IYouTubeEmbedCallback::onLongPress);
            }

            @Override
            public void onRowDrag(int phase, int value) {
                tellHost(cb -> cb.onRowDrag(phase, value));
            }

            @Override
            public void onSignIn() {
                tellHost(IYouTubeEmbedCallback::onSignInRequested);
            }

            @Override
            public void onExpand() {
                tellHost(IYouTubeEmbedCallback::onExpandRequested);
            }

            @Override
            public void onCollapse() {
                tellHost(IYouTubeEmbedCallback::onCollapseRequested);
            }

            @Override
            public void onSplit() {
                tellHost(IYouTubeEmbedCallback::onSplitRequested);
            }

            @Override
            public void onSearch() {
                tellHost(IYouTubeEmbedCallback::onSearchRequested);
            }

            @Override
            public void onSuggestionPick(String query) {
                pickSuggestion(query);
            }

            @Override
            public void onSearchDismissed() {
                tellHost(IYouTubeEmbedCallback::onSearchDismissed);
            }

            @Override
            public void onClose() {
                tellHost(IYouTubeEmbedCallback::onCloseRequested);
            }
        };
    }

    private PanelUi.Actions panelActions() {
        return new PanelUi.Actions() {
            @Override
            public void onPlay(List<String> ids, int index) {
                playback.play(ids, index);
            }

            @Override
            public void onSignIn() {
                tellHost(IYouTubeEmbedCallback::onSignInRequested);
            }

            @Override
            public void onCollapse() {
                tellHost(IYouTubeEmbedCallback::onCollapseRequested);
            }

            @Override
            public void onClose() {
                tellHost(IYouTubeEmbedCallback::onCloseRequested);
            }

            @Override
            public void onSplit() {
                tellHost(IYouTubeEmbedCallback::onSplitRequested);
            }

            @Override
            public void onSearch() {
                tellHost(IYouTubeEmbedCallback::onSearchRequested);
            }

            @Override
            public void onSuggestionPick(String query) {
                pickSuggestion(query);
            }

            @Override
            public void onSearchDismissed() {
                tellHost(IYouTubeEmbedCallback::onSearchDismissed);
            }

            @Override
            public void onExpand() {
                tellHost(IYouTubeEmbedCallback::onExpandRequested);
            }
        };
    }

    private interface HostCall {
        void call(IYouTubeEmbedCallback cb) throws RemoteException;
    }

    /** One callback to JaecooApp, if it is still there. */
    private void tellHost(HostCall call) {
        IYouTubeEmbedCallback cb = callback;
        if (cb != null) {
            try {
                call.call(cb);
            } catch (RemoteException ignored) {
                // host gone
            }
        }
    }

    private void ensureCore() {
        if (playback != null) {
            return;
        }
        thumbs = new ThumbLoader(THUMB_CACHE_BYTES);
        loader = Executors.newSingleThreadExecutor(r -> new Thread(r, "yt-embed-feed"));
        suggester = Executors.newSingleThreadExecutor(r -> new Thread(r, "yt-embed-suggest"));
        feed = new Feed(getCacheDir(), versionName(), UiTheme.languageTag(null), new Auth(this),
            new HttpTransport(), System::currentTimeMillis);
        playback = new Playback(this, new Playback.Listener() {
            @Override
            public void onState(int state, String videoId, String title) {
                route.playing(videoId != null);
                loadRelated(videoId);
                if (state == EmbedContract.STATE_PLAYING) {
                    route.hostPaused(false);
                }
                applyRoute();
                IYouTubeEmbedCallback cb = callback;
                if (cb != null) {
                    try {
                        cb.onState(state, videoId, title);
                    } catch (RemoteException ignored) {
                        // host gone
                    }
                }
            }

            @Override
            public void onError(int code) {
                if (card != null) {
                    card.showError(code);
                }
                if (panel != null) {
                    panel.showError(code);
                }
                IYouTubeEmbedCallback cb = callback;
                if (cb != null) {
                    try {
                        cb.onError(code);
                    } catch (RemoteException ignored) {
                        // host gone
                    }
                }
            }

            @Override
            public void onVideoSize(int width, int height) {
                if (card != null) {
                    card.onVideoSize(width, height);
                }
                if (panel != null) {
                    panel.onVideoSize(width, height);
                }
            }
        });
        keys = MediaKeys.create(this, playback);
    }

    /** A new video: what YouTube suggests after it becomes the next videos. Without an answer the queue copes. */
    private void loadRelated(String videoId) {
        if (videoId == null || videoId.equals(relatedTo)) {
            relatedTo = videoId;
            return;
        }
        relatedTo = videoId;
        final Feed from = feed;
        final Playback to = playback;
        if (loader == null || from == null || to == null) {
            return;
        }
        loader.execute(() -> {
            try {
                List<String> ids = new ArrayList<>();
                for (FeedVideo v : from.related(videoId, false).videos) {
                    ids.add(v.videoId);
                }
                post(() -> {
                    if (playback == to) {
                        to.suggest(videoId, ids);
                        applyRoute();
                    }
                });
            } catch (Throwable t) {
                // Never let the loader thread kill YouTube.
                Log.i(Embed.TAG, "related failed: "
                    + (t instanceof FeedError ? "code=" + ((FeedError) t).code : t.getClass().getSimpleName()));
            }
        });
    }

    private void setCallback(IYouTubeEmbedCallback cb) {
        if (cb == null || (callback != null && callback.asBinder() == cb.asBinder())) {
            return;
        }
        unlinkCallback();
        callback = cb;
        death = () -> post(this::releaseAll);
        try {
            cb.asBinder().linkToDeath(death, 0);
        } catch (RemoteException e) {
            post(this::releaseAll);
        }
    }

    private void unlinkCallback() {
        if (callback != null && death != null) {
            try {
                callback.asBinder().unlinkToDeath(death, 0);
            } catch (Throwable ignored) {
                // already dead
            }
        }
        callback = null;
        death = null;
    }

    private void releaseAll() {
        try {
            doDetach(EmbedContract.SURFACE_PANEL);
            doDetach(EmbedContract.SURFACE_CARD);
            route.panelOpen(false);
            route.audioOnly(false);
            route.hostPaused(false);
            if (keys != null) {
                keys.release();
                keys = null;
            }
            if (playback != null) {
                playback.release();
                playback = null;
            }
            if (thumbs != null) {
                thumbs.release();
                thumbs = null;
            }
            if (loader != null) {
                loader.shutdownNow();
                loader = null;
            }
            if (suggester != null) {
                suggester.shutdownNow();
                suggester = null;
            }
            feed = null;
            relatedTo = null;
            unlinkCallback();
        } catch (Throwable t) {
            Log.w(Embed.TAG, "release failed", t);
        }
    }

    /** The display's own context at its real density, whatever density YouTube's activities use. */
    private Context displayContext(Display display) {
        Context ctx = createDisplayContext(display);
        DisplayMetrics real = new DisplayMetrics();
        display.getRealMetrics(real);
        Configuration config = new Configuration(ctx.getResources().getConfiguration());
        config.densityDpi = real.densityDpi;
        return ctx.createConfigurationContext(config);
    }

    /** YouTube's own version for InnerTube, without the build number our patch appends (21.35.448.2). */
    private String versionName() {
        try {
            return ClientVersion.of(getPackageManager().getPackageInfo(getPackageName(), 0).versionName);
        } catch (Throwable t) {
            return ClientVersion.FALLBACK;
        }
    }

    private void post(Runnable r) {
        main.post(() -> {
            try {
                r.run();
            } catch (Throwable t) {
                Log.w(Embed.TAG, "embed call failed", t);
            }
        });
    }

    private <T> T onMain(Callable<T> block) {
        try {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                return block.call();
            }
            T out = MainCall.await(main::post, block, MAIN_TIMEOUT_MS);
            if (out == null) {
                Log.w(Embed.TAG, "embed call timed out or gave nothing");
            }
            return out;
        } catch (Throwable t) {
            Log.w(Embed.TAG, "embed call failed", t);
            return null;
        }
    }
}
