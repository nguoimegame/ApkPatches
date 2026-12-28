package app.jaecoo.extension.tiktok;

import android.content.Context;
import android.util.Log;
import android.view.TextureView;
import app.jaecoo.media3.common.AudioAttributes;
import app.jaecoo.media3.common.C;
import app.jaecoo.media3.common.MediaItem;
import app.jaecoo.media3.common.PlaybackException;
import app.jaecoo.media3.common.Player;
import app.jaecoo.media3.common.VideoSize;
import app.jaecoo.media3.database.StandaloneDatabaseProvider;
import app.jaecoo.media3.datasource.DataSource;
import app.jaecoo.media3.datasource.DefaultHttpDataSource;
import app.jaecoo.media3.datasource.cache.CacheDataSource;
import app.jaecoo.media3.datasource.cache.LeastRecentlyUsedCacheEvictor;
import app.jaecoo.media3.datasource.cache.SimpleCache;
import app.jaecoo.media3.exoplayer.DefaultLoadControl;
import app.jaecoo.media3.exoplayer.ExoPlayer;
import app.jaecoo.media3.exoplayer.source.ProgressiveMediaSource;
import java.io.File;

/**
 * The one player of the embed: a clip plays over and over (or once, with {@link #setAutoNext}) in whichever TextureView {@link #setVideoView} names, so
 * moving it between the card and the panel never reloads it. What was downloaded is kept on disk (up to
 * {@link #CACHE_BYTES}), so a loop does not use the car's data again. Main thread only.
 */
final class Playback {

    interface Listener {
        void onState(int state);

        void onVideoSize(int width, int height);

        void onFirstFrame();

        /** The clip ran to its end; only with {@link #setAutoNext}. */
        void onEnded();

        /** The clip does not play from any of its servers. */
        void onFailed();
    }

    private static final long CACHE_BYTES = 96L * 1024 * 1024;
    /** The feed has clips of hundreds of MB: never hold more than this in memory. */
    private static final int BUFFER_BYTES = 16 * 1024 * 1024;
    private static final int BUFFER_MIN_MS = 10_000;
    private static final int BUFFER_MAX_MS = 20_000;
    private static final int BUFFER_START_MS = 500;
    private static final int BUFFER_RESUME_MS = 1500;

    /** One per process: a second SimpleCache on the same folder throws. */
    private static SimpleCache cache;

    private final Context context;
    private final Listener listener;
    private ExoPlayer player;
    private TextureView view;
    private Clip clip;
    private int server;
    private int state = EmbedContract.STATE_IDLE;
    private boolean autoNext;

    Playback(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    int state() {
        return state;
    }

    boolean loaded() {
        return clip != null;
    }

    long position() {
        return player == null || clip == null ? 0 : player.getCurrentPosition();
    }

    long duration() {
        long d = player == null || clip == null ? 0 : player.getDuration();
        return d == C.TIME_UNSET ? 0 : d;
    }

    /** Plays [next] from [fromMs]; the clip before it gives way without passing through idle. */
    void play(Clip next, long fromMs) {
        clip = next;
        server = 0;
        start(fromMs);
    }

    /** True: a clip plays once and {@link Listener#onEnded} says so; false: it loops. */
    void setAutoNext(boolean on) {
        autoNext = on;
        if (player != null) {
            player.setRepeatMode(repeatMode());
        }
    }

    /**
     * The clip ran to its end and nobody paused it since. Paused there it counts as paused, and playing on from that
     * ends it again.
     */
    boolean ended() {
        return player != null && clip != null && player.getPlaybackState() == Player.STATE_ENDED
            && player.getPlayWhenReady();
    }

    /** The current clip from its start again. */
    void replay() {
        if (player != null && clip != null) {
            player.seekTo(0);
        }
    }

    private int repeatMode() {
        return autoNext ? Player.REPEAT_MODE_OFF : Player.REPEAT_MODE_ONE;
    }

    void toggle() {
        if (player != null && clip != null) {
            player.setPlayWhenReady(!player.getPlayWhenReady());
        }
    }

    void resume() {
        if (player != null && clip != null) {
            player.setPlayWhenReady(true);
        }
    }

    void pause() {
        if (player != null) {
            player.setPlayWhenReady(false);
        }
    }

    void stop() {
        clip = null;
        if (player != null) {
            // Lets go of the audio focus too.
            player.setPlayWhenReady(false);
            player.stop();
            player.clearMediaItems();
        }
        setState(EmbedContract.STATE_IDLE);
    }

    /** Draws the video into [target]; null takes it off every surface. */
    void setVideoView(TextureView target) {
        if (target == view) {
            return;
        }
        view = target;
        if (player == null) {
            return;
        }
        if (target == null) {
            player.clearVideoSurface();
        } else {
            player.setVideoTextureView(target);
        }
    }

    void release() {
        clip = null;
        if (player != null) {
            player.release();
            player = null;
        }
    }

    private void start(long fromMs) {
        ExoPlayer p = ensurePlayer();
        ProgressiveMediaSource source = new ProgressiveMediaSource.Factory(dataSource())
            // The servers' links change with every feed page: the clip's id finds it in the cache.
            .createMediaSource(new MediaItem.Builder().setUri(clip.urls.get(server)).setCustomCacheKey(clip.id).build());
        setState(EmbedContract.STATE_LOADING);
        p.setMediaSource(source, fromMs);
        p.prepare();
        p.setPlayWhenReady(true);
    }

    private DataSource.Factory dataSource() {
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true);
        try {
            if (cache == null) {
                cache = new SimpleCache(new File(context.getCacheDir(), "jaecoo-embed"),
                    new LeastRecentlyUsedCacheEvictor(CACHE_BYTES), new StandaloneDatabaseProvider(context));
            }
            return new CacheDataSource.Factory().setCache(cache).setUpstreamDataSourceFactory(http)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR);
        } catch (RuntimeException e) {
            Log.w(Embed.TAG, "no video cache", e);
            return http;
        }
    }

    private ExoPlayer ensurePlayer() {
        if (player != null) {
            return player;
        }
        ExoPlayer p = new ExoPlayer.Builder(context)
            .setLoadControl(new DefaultLoadControl.Builder()
                .setBufferDurationsMs(BUFFER_MIN_MS, BUFFER_MAX_MS, BUFFER_START_MS, BUFFER_RESUME_MS)
                .setTargetBufferBytes(BUFFER_BYTES)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build())
            .build();
        // With audio focus: YouTube, music and TikTok never play together.
        p.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(), true);
        // A card must not switch the head unit's refresh rate: that blacks out the whole screen.
        p.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        p.setRepeatMode(repeatMode());
        if (view != null) {
            p.setVideoTextureView(view);
        }
        p.addListener(new Player.Listener() {
            @Override
            public void onEvents(Player source, Player.Events events) {
                if (clip == null || !events.containsAny(Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    return;
                }
                if (ended()) {
                    listener.onEnded();
                    return;
                }
                if (source.isPlaying()) {
                    setState(EmbedContract.STATE_PLAYING);
                } else if (!source.getPlayWhenReady()) {
                    setState(EmbedContract.STATE_PAUSED);
                } else {
                    setState(EmbedContract.STATE_LOADING);
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize size) {
                listener.onVideoSize(size.width, size.height);
            }

            @Override
            public void onRenderedFirstFrame() {
                listener.onFirstFrame();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.w(Embed.TAG, "player error " + error.getErrorCodeName() + " server " + server);
                if (clip == null) {
                    return;
                }
                server++;
                if (server < clip.urls.size()) {
                    start(p.getCurrentPosition());
                } else {
                    stop();
                    listener.onFailed();
                }
            }
        });
        player = p;
        return p;
    }

    private void setState(int newState) {
        if (state != newState) {
            state = newState;
            listener.onState(newState);
        }
    }
}
