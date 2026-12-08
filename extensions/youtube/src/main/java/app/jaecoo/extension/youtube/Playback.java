package app.jaecoo.extension.youtube;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.SurfaceView;
import app.jaecoo.media3.common.AudioAttributes;
import app.jaecoo.media3.common.C;
import app.jaecoo.media3.common.MediaItem;
import app.jaecoo.media3.common.PlaybackException;
import app.jaecoo.media3.common.Player;
import app.jaecoo.media3.common.VideoSize;
import app.jaecoo.media3.datasource.DefaultHttpDataSource;
import app.jaecoo.media3.exoplayer.ExoPlayer;
import app.jaecoo.media3.exoplayer.source.MergingMediaSource;
import app.jaecoo.media3.exoplayer.source.ProgressiveMediaSource;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one player of the embed: the H.264 video and AAC audio streams merged in a relocated
 * ExoPlayer (app.jaecoo.media3), drawn into whichever SurfaceView {@link #setVideoView} names, so
 * moving the video between the card and the panel never reloads it. All methods on the main thread.
 */
final class Playback {

    interface Listener {
        void onState(int state, String videoId, String title);

        void onError(int code);

        void onVideoSize(int width, int height);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService fetcher = Executors.newSingleThreadExecutor(r -> new Thread(r, "yt-embed-fetch"));
    private final MorpheStreams streams = new MorpheStreams();

    private ExoPlayer player;
    private SurfaceView view;
    private String videoId;
    private String title = "";
    private int state = EmbedContract.STATE_IDLE;
    private int generation;

    Playback(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    String videoId() {
        return videoId;
    }

    String title() {
        return title;
    }

    int state() {
        return state;
    }

    boolean hasVideo() {
        return videoId != null;
    }

    long position() {
        return player == null ? 0 : player.getCurrentPosition();
    }

    long duration() {
        if (player == null) {
            return 0;
        }
        long d = player.getDuration();
        return d == C.TIME_UNSET ? 0 : d;
    }

    /** Loads [id] and plays it; a video already playing stops first. */
    void play(String id) {
        if (id == null) {
            return;
        }
        stop();
        videoId = id;
        title = "";
        final int gen = ++generation;
        setState(EmbedContract.STATE_LOADING);
        fetcher.execute(() -> {
            long t0 = System.currentTimeMillis();
            try {
                MorpheStreams.Streams s = streams.fetch(context, id);
                Log.i(Embed.TAG, "streams ready in " + (System.currentTimeMillis() - t0) + " ms");
                main.post(() -> {
                    if (gen == generation) {
                        start(s);
                    }
                });
            } catch (MorpheStreams.UnsupportedBuild e) {
                Log.w(Embed.TAG, "unsupported YouTube build", e);
                main.post(() -> failed(gen, EmbedContract.ERROR_UNSUPPORTED_BUILD));
            } catch (MorpheStreams.Unavailable e) {
                Log.w(Embed.TAG, "video unavailable: " + e.getMessage());
                main.post(() -> failed(gen, EmbedContract.ERROR_VIDEO_UNAVAILABLE));
            } catch (Throwable t) {
                Log.w(Embed.TAG, "stream fetch failed", t);
                main.post(() -> failed(gen, EmbedContract.ERROR_VIDEO_UNAVAILABLE));
            }
        });
    }

    void toggle() {
        if (player != null) {
            player.setPlayWhenReady(!player.getPlayWhenReady());
        }
    }

    void seekBy(long ms) {
        if (player != null) {
            long target = Math.max(0, player.getCurrentPosition() + ms);
            long d = duration();
            player.seekTo(d > 0 ? Math.min(target, d) : target);
        }
    }

    void seekTo(long ms) {
        if (player != null) {
            player.seekTo(Math.max(0, ms));
        }
    }

    void pause() {
        if (player != null) {
            player.setPlayWhenReady(false);
        }
    }

    /** Stops and forgets the video. */
    void stop() {
        generation++;
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        fetcher.execute(streams::clear);
        boolean had = videoId != null;
        videoId = null;
        title = "";
        if (had || state != EmbedContract.STATE_IDLE) {
            setState(EmbedContract.STATE_IDLE);
        }
    }

    /** Draws the video into [target]; null takes it off every surface (the sound keeps going). */
    void setVideoView(SurfaceView target) {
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
            player.setVideoSurfaceView(target);
        }
    }

    void release() {
        generation++;
        if (player != null) {
            player.release();
            player = null;
        }
        fetcher.execute(streams::close);
        fetcher.shutdown();
    }

    private void start(MorpheStreams.Streams s) {
        title = s.title;
        ExoPlayer p = ensurePlayer();
        ProgressiveMediaSource.Factory factory = new ProgressiveMediaSource.Factory(new DefaultHttpDataSource.Factory());
        p.setMediaSource(new MergingMediaSource(
            factory.createMediaSource(MediaItem.fromUri(s.videoUrl)),
            factory.createMediaSource(MediaItem.fromUri(s.audioUrl))));
        p.prepare();
        p.setPlayWhenReady(true);
        setState(EmbedContract.STATE_LOADING);
    }

    private void failed(int gen, int code) {
        if (gen != generation) {
            return;
        }
        videoId = null;
        title = "";
        setState(EmbedContract.STATE_IDLE);
        listener.onError(code);
    }

    private ExoPlayer ensurePlayer() {
        if (player != null) {
            return player;
        }
        ExoPlayer p = new ExoPlayer.Builder(context).build();
        p.setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build(), true);
        // A card must not switch the head unit's refresh rate: that blacks out the whole screen.
        p.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        if (view != null) {
            p.setVideoSurfaceView(view);
        }
        p.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                if (videoId == null) {
                    return;
                }
                if (isPlaying) {
                    setState(EmbedContract.STATE_PLAYING);
                } else if (p.getPlaybackState() != Player.STATE_BUFFERING) {
                    setState(EmbedContract.STATE_PAUSED);
                }
            }

            @Override
            public void onPlaybackStateChanged(int playbackState) {
                if (videoId != null && playbackState == Player.STATE_BUFFERING) {
                    setState(EmbedContract.STATE_LOADING);
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize size) {
                listener.onVideoSize(size.width, size.height);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.w(Embed.TAG, "player error " + error.getErrorCodeName());
                stop();
                listener.onError(EmbedContract.ERROR_VIDEO_UNAVAILABLE);
            }
        });
        player = p;
        return p;
    }

    private void setState(int newState) {
        state = newState;
        listener.onState(newState, videoId, title);
    }
}
