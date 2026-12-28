package app.jaecoo.extension.tiktok;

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
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Display;
import android.view.SurfaceControlViewHost;
import android.view.TextureView;
import app.jaecoo.tiktok.ITikTokEmbed;
import app.jaecoo.tiktok.ITikTokEmbedCallback;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The TikTok card of JaecooApp's JLauncher, served from inside the patched TikTok Lite: the card and the panel are two
 * SurfaceControlViewHosts sharing one {@link Playback}; {@link VideoRoute} decides which one draws the video. Only
 * JaecooApp may call ({@link CallerGate}). Contract: ../JaecooApp/docs/tiktok-embed-contract.md. Nothing here may
 * crash TikTok: every Binder call catches everything.
 */
@TargetApi(Build.VERSION_CODES.R)
public final class TikTokEmbedService extends Service {

    private static final long MAIN_TIMEOUT_MS = 5000;
    private static final int COVER_CACHE_BYTES = 16 * 1024 * 1024;
    /** The videos' links expire: an older feed is fetched again before anything of it plays. */
    private static final long FEED_LIFE_MS = 60 * 60 * 1000L;
    /** Pages in a row that bring nothing new before we stop asking. */
    private static final int MAX_EMPTY_PAGES = 3;
    /** How long the card says that no new video came. */
    private static final long NO_MORE_MS = 4000;
    private static final String PREFS = "jaecoo_embed";
    private static final String PREF_AUTO_NEXT = "auto_next";

    /**
     * The feed and the place in it outlive the service: JaecooApp unbinds whenever JLauncher is left, and coming back
     * shows the same video. Main thread only.
     */
    private static final FeedQueue QUEUE = new FeedQueue();
    private static TikTokApi.Page lastPage;
    private static long fetchedAt;
    private static String resumeId;
    private static long resumeMs;

    private final Handler main = new Handler(Looper.getMainLooper());
    /** Main thread only: no attach may start the player again after onDestroy. */
    private boolean destroyed;
    private final VideoRoute route = new VideoRoute();

    private TikTokApi api;
    private Playback playback;
    private MediaKeys keys;
    private CoverLoader covers;
    private ExecutorService loader;
    private boolean fetching;
    private boolean autoNext;
    /** The driver asked for a video after the last one: it plays as soon as it is there. */
    private boolean nextWanted;
    private int more = StageUi.MORE_NONE;
    private final Runnable hideMore = () -> showMore(StageUi.MORE_NONE);
    private int error;
    private ITikTokEmbedCallback callback;
    private IBinder.DeathRecipient death;

    private SurfaceControlViewHost cardHost;
    private StageUi card;
    private SurfaceControlViewHost panelHost;
    private StageUi panel;

    private final ITikTokEmbed.Stub binder = new ITikTokEmbed.Stub() {
        @Override
        public int apiVersion() {
            return EmbedContract.API_VERSION;
        }

        @Override
        public Bundle attach(int surface, IBinder hostToken, int displayId, int width, int height, Bundle hostConfig,
                             ITikTokEmbedCallback cb) {
            if (!CallerGate.allowed(TikTokEmbedService.this)) {
                return new Bundle();
            }
            Bundle out = onMain(() -> doAttach(surface, hostToken, displayId, width, height, hostConfig, cb));
            return out == null ? new Bundle() : out;
        }

        @Override
        public void relayout(int surface, int width, int height, Bundle hostConfig) {
            fromHost(() -> doRelayout(surface, width, height, hostConfig));
        }

        @Override
        public void detach(int surface) {
            fromHost(() -> doDetach(surface));
        }

        @Override
        public void setPanelOpen(boolean open) {
            fromHost(() -> {
                route.panelOpen(open);
                apply();
            });
        }

        @Override
        public void pause() {
            fromHost(() -> {
                route.hostPaused(true);
                forgetNext();
                if (playback != null) {
                    playback.pause();
                }
                apply();
            });
        }

        @Override
        public void stop() {
            fromHost(() -> {
                forgetNext();
                if (playback != null) {
                    remember();
                    playback.stop();
                }
            });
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

    // --- surfaces (main thread) ---

    private Bundle doAttach(int surface, IBinder hostToken, int displayId, int width, int height, Bundle config,
                            ITikTokEmbedCallback cb) {
        if (destroyed) {
            return null;
        }
        setCallback(cb);
        ensureCore();
        releaseSurface(surface);
        DisplayManager dm = getSystemService(DisplayManager.class);
        Display display = dm.getDisplay(displayId);
        if (display == null) {
            display = dm.getDisplay(Display.DEFAULT_DISPLAY);
        }
        Context ui = displayContext(display);
        boolean isPanel = surface == EmbedContract.SURFACE_PANEL;
        StageUi stage = new StageUi(ui, theme(ui, config), isPanel, covers, stageActions());
        SurfaceControlViewHost host = new SurfaceControlViewHost(ui, display, hostToken);
        host.setView(stage.root(), width, height);
        if (isPanel) {
            panel = stage;
            panelHost = host;
        } else {
            card = stage;
            cardHost = host;
        }
        route.attached(surface, true);
        route.hostPaused(false);
        refreshFeed();
        apply();
        Log.i(Embed.TAG, "attached surface=" + surface + " " + width + "x" + height);
        Bundle out = new Bundle();
        out.putParcelable(EmbedContract.KEY_SURFACE_PACKAGE, host.getSurfacePackage());
        return out;
    }

    private void doRelayout(int surface, int width, int height, Bundle config) {
        boolean isPanel = surface == EmbedContract.SURFACE_PANEL;
        SurfaceControlViewHost host = isPanel ? panelHost : cardHost;
        StageUi stage = isPanel ? panel : card;
        if (host == null || stage == null) {
            return;
        }
        host.relayout(width, height);
        if (config != null) {
            stage.setTheme(theme(stage.root().getContext(), config));
        }
        apply();
    }

    private void doDetach(int surface) {
        releaseSurface(surface);
        route.attached(surface, false);
        apply();
    }

    private void releaseSurface(int surface) {
        boolean isPanel = surface == EmbedContract.SURFACE_PANEL;
        SurfaceControlViewHost host = isPanel ? panelHost : cardHost;
        if (host != null) {
            host.release();
        }
        if (isPanel) {
            panelHost = null;
            panel = null;
        } else {
            cardHost = null;
            card = null;
        }
    }

    private static UiTheme theme(Context ui, Bundle config) {
        return UiTheme.from(config, ui.getResources().getDisplayMetrics().density);
    }

    /** Puts the video where the route says and shows the current state on both surfaces. */
    private void apply() {
        if (playback == null) {
            return;
        }
        int target = route.target();
        StageUi on = target == EmbedContract.SURFACE_PANEL ? panel : target == EmbedContract.SURFACE_CARD ? card : null;
        TextureView view = on == null ? null : on.videoView();
        playback.setVideoView(view);
        if (route.shouldPause()) {
            playback.pause();
        }
        show(card, route.isPanelOpen());
        show(panel, false);
        if (keys != null) {
            keys.update(route.mediaKeys(playback.loaded()), playback, QUEUE.current());
        }
    }

    private void show(StageUi stage, boolean away) {
        if (stage != null) {
            stage.setAutoNext(autoNext);
            stage.setClips(QUEUE.current(), QUEUE.peekNext(), QUEUE.peekPrevious());
            stage.setState(playback.state(), error, away);
            stage.setMore(more);
        }
    }

    private StageUi.Actions stageActions() {
        return new StageUi.Actions() {
            @Override
            public void onTap() {
                if (playback.loaded()) {
                    playback.toggle();
                } else {
                    playCurrent();
                }
            }

            @Override
            public void onStep(int step) {
                moveBy(step);
            }

            @Override
            public void onAutoStep() {
                autoStep();
            }

            @Override
            public void onLongPress() {
                tellHost(ITikTokEmbedCallback::onLongPress);
            }

            @Override
            public void onRowDrag(int phase, int value) {
                tellHost(cb -> cb.onRowDrag(phase, value));
            }

            @Override
            public void onRetry() {
                refreshFeed();
                apply();
            }

            @Override
            public void onOpenApp() {
                tellHost(ITikTokEmbedCallback::onOpenAppRequested);
            }

            @Override
            public void onExpand() {
                tellHost(ITikTokEmbedCallback::onExpandRequested);
            }

            @Override
            public void onCollapse() {
                tellHost(ITikTokEmbedCallback::onCollapseRequested);
            }

            @Override
            public void onSplit() {
                tellHost(ITikTokEmbedCallback::onSplitRequested);
            }

            @Override
            public void onClose() {
                tellHost(ITikTokEmbedCallback::onCloseRequested);
            }

            @Override
            public void onAutoNext() {
                setAutoNext(!autoNext);
            }
        };
    }

    // --- videos (main thread) ---

    private void playCurrent() {
        Clip clip = QUEUE.current();
        if (clip == null || playback == null) {
            return;
        }
        route.hostPaused(false);
        playback.play(clip, clip.id.equals(resumeId) ? resumeMs : 0);
        resumeId = null;
        if (QUEUE.needsMore()) {
            fetch(false, 0);
        }
        apply();
    }

    /** The next (1) or previous (-1) video plays. At the end of the feed the video stays and more is asked for. */
    private void moveBy(int step) {
        boolean moved = step > 0 ? QUEUE.next() : QUEUE.previous();
        if (moved || step < 0) {
            forgetNext();
        }
        if (moved) {
            playCurrent();
        } else if (step > 0 && !QUEUE.isEmpty()) {
            nextWanted = true;
            showMore(StageUi.MORE_LOADING);
            fetch(false, 0);
        }
    }

    private void forgetNext() {
        nextWanted = false;
        showMore(StageUi.MORE_NONE);
    }

    /** A new video was asked for and did not come: say so for a moment; another swipe tries again. */
    private void nextFailed() {
        if (nextWanted) {
            nextWanted = false;
            showMore(StageUi.MORE_FAILED);
            main.postDelayed(hideMore, NO_MORE_MS);
        }
    }

    private void showMore(int state) {
        main.removeCallbacks(hideMore);
        more = state;
        if (card != null) {
            card.setMore(state);
        }
        if (panel != null) {
            panel.setMore(state);
        }
    }

    private void setAutoNext(boolean on) {
        autoNext = on;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_AUTO_NEXT, on).apply();
        playback.setAutoNext(on);
        apply();
    }

    /** The slide takes a moment: paused, left or moved on meanwhile, the next video must not start by itself. */
    private void autoStep() {
        if (playback != null && playback.ended()) {
            moveBy(1);
        }
    }

    /** With auto scroll on: the next video slides in, or this one plays again when there is none to go to. */
    private void onVideoEnded() {
        int target = route.target();
        StageUi on = target == EmbedContract.SURFACE_PANEL ? panel : target == EmbedContract.SURFACE_CARD ? card : null;
        if (AutoNext.moves(autoNext, QUEUE.peekNext() != null, on != null && on.busy())) {
            if (on == null) {
                autoStep();
            } else {
                on.slideNext();
            }
            return;
        }
        playback.replay();
        if (QUEUE.needsMore()) {
            fetch(false, 0);
        }
    }

    private void onVideoFailed() {
        if (QUEUE.failed() && QUEUE.next()) {
            playCurrent();
            return;
        }
        fail(EmbedContract.ERROR_VIDEOS_FAIL);
    }

    private void fail(int code) {
        error = code;
        tellHost(cb -> {
            cb.onState(EmbedContract.STATE_ERROR);
            cb.onError(code);
        });
        apply();
    }

    /** Where the video is, so that it goes on from there when it is played again. */
    private void remember() {
        Clip clip = QUEUE.current();
        if (clip != null && playback != null && playback.loaded()) {
            resumeId = clip.id;
            resumeMs = playback.position();
        }
    }

    // --- feed ---

    /** Fetches the first page when there is none, it is old, or the last try failed. Never before the terms. */
    private void refreshFeed() {
        try {
            if (!api.termsAccepted()) {
                fail(EmbedContract.ERROR_TERMS);
                return;
            }
        } catch (TikTokApi.Unsupported e) {
            Log.w(Embed.TAG, "unsupported TikTok build", e);
            fail(EmbedContract.ERROR_UNSUPPORTED_BUILD);
            return;
        }
        boolean stale = SystemClock.elapsedRealtime() - fetchedAt > FEED_LIFE_MS && !playback.loaded();
        if (error == EmbedContract.ERROR_VIDEOS_FAIL || stale) {
            QUEUE.clear();
        }
        error = 0;
        if (QUEUE.isEmpty()) {
            fetch(true, 0);
        }
    }

    private void fetch(boolean first, int emptyPages) {
        if (fetching || loader == null) {
            return;
        }
        fetching = true;
        final TikTokApi from = api;
        final TikTokApi.Page after = first ? null : lastPage;
        loader.execute(() -> {
            try {
                TikTokApi.Page page = from.load(after);
                post(() -> onPage(page, emptyPages));
            } catch (TikTokApi.Unsupported e) {
                Log.w(Embed.TAG, "unsupported TikTok build", e);
                post(() -> onFetchFailed(EmbedContract.ERROR_UNSUPPORTED_BUILD));
            } catch (Throwable t) {
                // Never let the loader thread kill TikTok.
                Log.w(Embed.TAG, "feed not loaded: " + t.getMessage());
                post(() -> onFetchFailed(EmbedContract.ERROR_NETWORK));
            }
        });
    }

    private void onPage(TikTokApi.Page page, int emptyPages) {
        fetching = false;
        lastPage = page;
        fetchedAt = SystemClock.elapsedRealtime();
        boolean grew = QUEUE.add(page.clips);
        Log.i(Embed.TAG, "feed page: " + page.clips.size() + " videos, new=" + grew);
        if (!grew) {
            if (emptyPages + 1 < MAX_EMPTY_PAGES) {
                fetch(false, emptyPages + 1);
            } else if (QUEUE.isEmpty()) {
                fail(EmbedContract.ERROR_NETWORK);
            } else {
                nextFailed();
            }
        } else if (nextWanted) {
            moveBy(1);
        }
        apply();
    }

    /** Without a next page the videos already there go on; only an empty card has something to say. */
    private void onFetchFailed(int code) {
        fetching = false;
        if (QUEUE.isEmpty()) {
            fail(code);
        } else {
            nextFailed();
        }
    }

    // --- life ---

    private void ensureCore() {
        if (playback != null) {
            return;
        }
        api = new TikTokApi(getClassLoader());
        covers = new CoverLoader(COVER_CACHE_BYTES);
        loader = Executors.newSingleThreadExecutor(r -> new Thread(r, "tt-embed-feed"));
        fetching = false;
        error = 0;
        playback = new Playback(this, new Playback.Listener() {
            @Override
            public void onState(int state) {
                if (state == EmbedContract.STATE_PLAYING) {
                    QUEUE.played();
                    route.hostPaused(false);
                }
                apply();
                tellHost(cb -> cb.onState(state));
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

            @Override
            public void onFirstFrame() {
                StageUi on = route.target() == EmbedContract.SURFACE_PANEL ? panel : card;
                if (on != null) {
                    on.onFirstFrame();
                }
            }

            @Override
            public void onFailed() {
                onVideoFailed();
            }

            @Override
            public void onEnded() {
                // Posted: moving on changes the player, which is still handing out its events here.
                post(() -> {
                    if (playback != null && playback.ended()) {
                        onVideoEnded();
                    }
                });
            }
        });
        autoNext = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_AUTO_NEXT, false);
        playback.setAutoNext(autoNext);
        keys = MediaKeys.create(this, new MediaKeys.Controls() {
            @Override
            public void play() {
                playback.resume();
            }

            @Override
            public void pause() {
                playback.pause();
            }

            @Override
            public void next() {
                moveBy(1);
            }

            @Override
            public void previous() {
                moveBy(-1);
            }
        });
    }

    private void releaseAll() {
        try {
            remember();
            forgetNext();
            doDetach(EmbedContract.SURFACE_PANEL);
            doDetach(EmbedContract.SURFACE_CARD);
            route.panelOpen(false);
            route.hostPaused(false);
            if (keys != null) {
                keys.release();
                keys = null;
            }
            if (playback != null) {
                playback.release();
                playback = null;
            }
            if (covers != null) {
                covers.release();
                covers = null;
            }
            if (loader != null) {
                loader.shutdownNow();
                loader = null;
            }
            unlinkCallback();
        } catch (Throwable t) {
            Log.w(Embed.TAG, "release failed", t);
        }
    }

    private interface HostCall {
        void call(ITikTokEmbedCallback cb) throws RemoteException;
    }

    /** One callback to JaecooApp, if it is still there. */
    private void tellHost(HostCall call) {
        ITikTokEmbedCallback cb = callback;
        if (cb != null) {
            try {
                call.call(cb);
            } catch (RemoteException ignored) {
                // host gone
            }
        }
    }

    private void setCallback(ITikTokEmbedCallback cb) {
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
            } catch (RuntimeException ignored) {
                // already dead
            }
        }
        callback = null;
        death = null;
    }

    /** The display's own context at its real density, whatever density TikTok's activities use. */
    private Context displayContext(Display display) {
        Context ctx = createDisplayContext(display);
        DisplayMetrics real = new DisplayMetrics();
        display.getRealMetrics(real);
        Configuration config = new Configuration(ctx.getResources().getConfiguration());
        config.densityDpi = real.densityDpi;
        return ctx.createConfigurationContext(config);
    }

    private void fromHost(Runnable run) {
        if (CallerGate.allowed(this)) {
            post(run);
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
