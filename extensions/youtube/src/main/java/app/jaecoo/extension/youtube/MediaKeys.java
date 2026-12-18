package app.jaecoo.extension.youtube;

import android.annotation.TargetApi;
import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * The media session behind the steering wheel's next, previous and play/pause keys: the head unit sends them to the
 * session of the app that plays the sound. It is active only while {@link VideoRoute#mediaKeys()} says so. The title
 * of the video is in its metadata, so media widgets and the instrument cluster show it. Main thread only.
 */
@TargetApi(Build.VERSION_CODES.R)
final class MediaKeys extends MediaSession.Callback {

    private static final long ACTIONS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
        | PlaybackState.ACTION_SKIP_TO_PREVIOUS;

    private final Playback playback;
    private final MediaSession session;
    /** An inactive session can still be handed a key, so every command checks this too. */
    private boolean on;

    private MediaKeys(Context context, Playback playback) {
        this.playback = playback;
        session = new MediaSession(context, "jaecoo-youtube-card");
        session.setCallback(this, new Handler(Looper.getMainLooper()));
    }

    /** Null when the system refuses a session: the card then works without the keys. */
    static MediaKeys create(Context context, Playback playback) {
        try {
            return new MediaKeys(context, playback);
        } catch (Throwable t) {
            Log.w(Embed.TAG, "no media session", t);
            return null;
        }
    }

    void update(boolean accept) {
        try {
            on = accept;
            int state = PlaybackState.STATE_NONE;
            float speed = 0;
            if (accept) {
                if (playback.state() == EmbedContract.STATE_PLAYING) {
                    state = PlaybackState.STATE_PLAYING;
                    speed = 1;
                } else if (playback.state() == EmbedContract.STATE_LOADING) {
                    state = PlaybackState.STATE_BUFFERING;
                } else {
                    state = PlaybackState.STATE_PAUSED;
                }
                session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, playback.title())
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, playback.duration())
                    .build());
            }
            session.setPlaybackState(new PlaybackState.Builder()
                .setActions(accept ? ACTIONS : 0)
                .setState(state, accept ? playback.position() : 0, speed)
                .build());
            session.setActive(accept);
        } catch (Throwable t) {
            Log.w(Embed.TAG, "media session update failed", t);
        }
    }

    void release() {
        on = false;
        try {
            session.release();
        } catch (Throwable t) {
            Log.w(Embed.TAG, "media session release failed", t);
        }
    }

    @Override
    public void onPlay() {
        command(() -> {
            if (playback.state() == EmbedContract.STATE_PAUSED) {
                playback.toggle();
            }
        });
    }

    @Override
    public void onPause() {
        command(playback::pause);
    }

    @Override
    public void onSkipToNext() {
        command(playback::next);
    }

    @Override
    public void onSkipToPrevious() {
        command(playback::previous);
    }

    private void command(Runnable run) {
        if (!on) {
            return;
        }
        try {
            run.run();
        } catch (Throwable t) {
            Log.w(Embed.TAG, "media key failed", t);
        }
    }
}
