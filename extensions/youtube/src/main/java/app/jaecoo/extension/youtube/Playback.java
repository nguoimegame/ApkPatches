package app.jaecoo.extension.youtube;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.TextureView;
import app.jaecoo.media3.common.AudioAttributes;
import app.jaecoo.media3.common.C;
import app.jaecoo.media3.common.MediaItem;
import app.jaecoo.media3.common.PlaybackException;
import app.jaecoo.media3.common.Player;
import app.jaecoo.media3.common.VideoSize;
import app.jaecoo.media3.datasource.HttpDataSource;
import app.jaecoo.media3.exoplayer.ExoPlayer;
import app.jaecoo.media3.exoplayer.source.MergingMediaSource;
import app.jaecoo.media3.exoplayer.source.ProgressiveMediaSource;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The one player of the embed: the H.264 video and AAC audio streams merged in a relocated
 * ExoPlayer (app.jaecoo.media3), drawn into whichever TextureView {@link #setVideoView} names, so
 * moving the video between the card and the panel never reloads it. A {@link PlayQueue} says what
 * next and previous play; a video that ends plays the next.
 * All methods on the main thread.
 */
final class Playback {

    interface Listener {
        void onState(int state, String videoId, String title);

        /** @param code a contract code (1 to 4) or a {@link PlaybackFailure} code */
        void onError(int code);

        void onVideoSize(int width, int height);
    }

    private final Context context;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService fetcher = Executors.newSingleThreadExecutor(r -> new Thread(r, "yt-embed-fetch"));
    private final PlayQueue queue = new PlayQueue();

    private ExoPlayer player;
    private TextureView view;
    private String videoId;
    private String title = "";
    private String currentUserAgent;
    private boolean triedFallback;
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

    boolean hasNext() {
        return queue.hasNext();
    }

    boolean hasPrevious() {
        return queue.hasPrevious();
    }

    /** Plays the video [index] of [ids], the list it was tapped in. */
    void play(List<String> ids, int index) {
        queue.set(ids, index);
        load(queue.current());
    }

    /** YouTube's suggestions for [forId]: the next videos while it is the one playing. */
    void suggest(String forId, List<String> ids) {
        queue.suggest(forId, ids);
    }

    /** The next video of the queue; false (nothing changes) at its end. */
    boolean next() {
        String id = queue.next();
        if (id == null) {
            return false;
        }
        load(id);
        return true;
    }

    /** The previous video of the queue; false (nothing changes) at its start. */
    boolean previous() {
        String id = queue.previous();
        if (id == null) {
            return false;
        }
        load(id);
        return true;
    }

    /**
     * Loads [id] and plays it. A video already playing gives way without passing through idle, so the
     * card stays on its player and the panel stays open between two videos.
     */
    private void load(String id) {
        if (id == null) {
            return;
        }
        generation++;
        // videoId null keeps the player's listener quiet while the old video stops.
        videoId = null;
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        videoId = id;
        title = "";
        currentUserAgent = null;
        triedFallback = false;
        final int gen = generation;
        setState(EmbedContract.STATE_LOADING);
        fetcher.execute(() -> {
            long t0 = System.currentTimeMillis();
            try {
                MorpheStreams.Streams s = MorpheStreams.fetch(context, id);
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
                Log.w(Embed.TAG, "video unavailable: " + e.getMessage() + " (" + e.detail + ")");
                main.post(() -> failed(gen, e.detail));
            } catch (Throwable t) {
                Log.w(Embed.TAG, "stream fetch failed", t);
                main.post(() -> failed(gen, PlaybackFailure.FETCH_OTHER));
            }
        });
    }

    void toggle() {
        if (player == null) {
            return;
        }
        if (player.getPlaybackState() == Player.STATE_ENDED) {
            // The last video of the queue ended: play it again.
            player.seekTo(0);
            player.setPlayWhenReady(true);
        } else {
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

    /** Stops and forgets the video and its queue. */
    void stop() {
        generation++;
        queue.clear();
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        boolean had = videoId != null;
        videoId = null;
        title = "";
        if (had || state != EmbedContract.STATE_IDLE) {
            setState(EmbedContract.STATE_IDLE);
        }
    }

    /** Draws the video into [target]; null takes it off every surface (the sound keeps going). */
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
        generation++;
        if (player != null) {
            player.release();
            player = null;
        }
        fetcher.shutdown();
    }

    private void start(MorpheStreams.Streams s) {
        title = s.title;
        currentUserAgent = s.userAgent;
        ExoPlayer p = ensurePlayer();
        p.setMediaSource(new MergingMediaSource(mediaSource(s.video, s.userAgent), mediaSource(s.audio, s.userAgent)));
        p.prepare();
        p.setPlayWhenReady(true);
        setState(EmbedContract.STATE_LOADING);
    }

    private static ProgressiveMediaSource mediaSource(MorpheStreams.Source source, String userAgent) {
        return new ProgressiveMediaSource.Factory(StreamDataSource.factory(source, userAgent))
            .createMediaSource(MediaItem.fromUri(source.url));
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
            p.setVideoTextureView(view);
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
                if (videoId == null) {
                    return;
                }
                if (playbackState == Player.STATE_BUFFERING) {
                    setState(EmbedContract.STATE_LOADING);
                } else if (playbackState == Player.STATE_ENDED) {
                    // Not from inside the player's own callback; the generation drops a stale end. At the
                    // end of the queue the video stays ended (onIsPlayingChanged already said paused).
                    final int gen = generation;
                    main.post(() -> {
                        if (gen == generation) {
                            next();
                        }
                    });
                }
            }

            @Override
            public void onVideoSizeChanged(VideoSize size) {
                listener.onVideoSize(size.width, size.height);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                int http = httpStatus(error);
                int detail = PlaybackFailure.ofPlayer(error.errorCode, http);
                Log.w(Embed.TAG, "player error " + error.getErrorCodeName() + " (" + detail + ")");
                if (http == 403 && !triedFallback && videoId != null) {
                    triedFallback = true;
                    retryWithFallback(videoId, generation, currentUserAgent, detail);
                    return;
                }
                stop();
                listener.onError(detail);
            }
        });
        player = p;
        return p;
    }

    /** The HTTP status a stream request was refused with; 0 when that is not why the player failed. */
    private static int httpStatus(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof HttpDataSource.InvalidResponseCodeException) {
                return ((HttpDataSource.InvalidResponseCodeException) t).responseCode;
            }
        }
        return 0;
    }

    private void retryWithFallback(String id, int gen, String failedUserAgent, int originalDetail) {
        Log.w(Embed.TAG, "retrying with fallback clients after runtime HTTP 403");
        if (player != null) {
            player.stop();
            player.clearMediaItems();
        }
        setState(EmbedContract.STATE_LOADING);
        fetcher.execute(() -> {
            MorpheStreams.Streams fallback = MorpheStreams.fetchFallbackAfter403(id, failedUserAgent);
            main.post(() -> {
                if (gen != generation) {
                    return;
                }
                if (fallback != null) {
                    start(fallback);
                } else {
                    stop();
                    listener.onError(originalDetail);
                }
            });
        });
    }

    private void setState(int newState) {
        state = newState;
        listener.onState(newState, videoId, title);
    }
}
