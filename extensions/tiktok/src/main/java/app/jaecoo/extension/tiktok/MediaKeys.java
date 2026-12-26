package app.jaecoo.extension.tiktok;

import android.content.Context;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

/**
 * The media session behind the steering wheel's next, previous and play/pause keys: the head unit sends them to the
 * session of the app that plays the sound. Active only while a video is loaded on screen. Main thread only.
 */
final class MediaKeys extends MediaSession.Callback {

    interface Controls {
        void play();

        void pause();

        void next();

        void previous();
    }

    private static final long ACTIONS = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE
        | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_SKIP_TO_NEXT
        | PlaybackState.ACTION_SKIP_TO_PREVIOUS;

    private final Controls controls;
    private final MediaSession session;
    /** An inactive session can still be handed a key, so every command checks this too. */
    private boolean on;

    private MediaKeys(Context context, Controls controls) {
        this.controls = controls;
        session = new MediaSession(context, "jaecoo-tiktok-card");
        session.setCallback(this, new Handler(Looper.getMainLooper()));
    }

    /** Null when the system refuses a session: the card then works without the keys. */
    static MediaKeys create(Context context, Controls controls) {
        try {
            return new MediaKeys(context, controls);
        } catch (RuntimeException e) {
            Log.w(Embed.TAG, "no media session", e);
            return null;
        }
    }

    void update(boolean accept, Playback playback, Clip clip) {
        try {
            on = accept;
            int state = PlaybackState.STATE_NONE;
            if (accept) {
                switch (playback.state()) {
                    case EmbedContract.STATE_PLAYING:
                        state = PlaybackState.STATE_PLAYING;
                        break;
                    case EmbedContract.STATE_LOADING:
                        state = PlaybackState.STATE_BUFFERING;
                        break;
                    default:
                        state = PlaybackState.STATE_PAUSED;
                        break;
                }
                session.setMetadata(new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, clip == null ? "" : clip.text)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, clip == null ? "" : "@" + clip.author)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, playback.duration())
                    .build());
            }
            session.setPlaybackState(new PlaybackState.Builder()
                .setActions(accept ? ACTIONS : 0)
                .setState(state, accept ? playback.position() : 0, state == PlaybackState.STATE_PLAYING ? 1 : 0)
                .build());
            session.setActive(accept);
        } catch (RuntimeException e) {
            Log.w(Embed.TAG, "media session update failed", e);
        }
    }

    void release() {
        on = false;
        try {
            session.release();
        } catch (RuntimeException e) {
            Log.w(Embed.TAG, "media session release failed", e);
        }
    }

    @Override
    public void onPlay() {
        command(controls::play);
    }

    @Override
    public void onPause() {
        command(controls::pause);
    }

    @Override
    public void onSkipToNext() {
        command(controls::next);
    }

    @Override
    public void onSkipToPrevious() {
        command(controls::previous);
    }

    private void command(Runnable run) {
        if (!on) {
            return;
        }
        try {
            run.run();
        } catch (RuntimeException e) {
            Log.w(Embed.TAG, "media key failed", e);
        }
    }
}
