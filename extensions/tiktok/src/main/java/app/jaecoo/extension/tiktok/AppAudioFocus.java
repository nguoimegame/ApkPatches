package app.jaecoo.extension.tiktok;

import android.annotation.TargetApi;
import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Audio focus for TikTok's own screen. TikTok plays without ever asking for it, and the Jaecoo J7 keeps its music
 * channel muted while nobody holds it. TikTok's player is unpacked at run time under names that change, so it is
 * watched from outside: the system's list of players says when a video runs, and pausing goes through the activity's
 * own onPause. {@link FocusGate} decides; the card's {@link Playback} has a focus of its own. Main thread only.
 */
@TargetApi(Build.VERSION_CODES.O)
final class AppAudioFocus implements FocusGate.Effects, Application.ActivityLifecycleCallbacks {

    private final AudioManager audio;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Instrumentation instrumentation = new Instrumentation();
    private final FocusGate gate = new FocusGate(this);
    private final AudioFocusRequest request;
    private final AudioManager.AudioPlaybackCallback players = new AudioManager.AudioPlaybackCallback() {
        @Override
        public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
            guard(() -> gate.playing(hasTikTokVideo(configs)));
        }
    };

    private WeakReference<Activity> front = new WeakReference<>(null);
    private int started;
    private boolean resumed;
    /** We are the ones calling the activity's onPause or onResume. */
    private boolean calling;

    private AppAudioFocus(Application app) {
        audio = app.getSystemService(AudioManager.class);
        request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                .build())
            .setOnAudioFocusChangeListener(change -> guard(() -> onFocus(change)), main)
            .build();
    }

    static void watch(Application app) {
        app.registerActivityLifecycleCallbacks(new AppAudioFocus(app));
    }

    /**
     * The list names no apps, but TikTok's player is the odd one that never says what it plays; music apps and our own
     * card say "media".
     */
    private static boolean hasTikTokVideo(List<AudioPlaybackConfiguration> configs) {
        for (AudioPlaybackConfiguration config : configs) {
            AudioAttributes what = config.getAudioAttributes();
            if (what.getUsage() == AudioAttributes.USAGE_UNKNOWN
                && what.getContentType() == AudioAttributes.CONTENT_TYPE_UNKNOWN) {
                return true;
            }
        }
        return false;
    }

    private void onFocus(int change) {
        Log.i(Embed.TAG, "app focus change " + change);
        switch (change) {
            case AudioManager.AUDIOFOCUS_GAIN:
                gate.gained();
                break;
            case AudioManager.AUDIOFOCUS_LOSS:
                gate.lost(false);
                break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT:
                gate.lost(true);
                break;
            default:
                // Ducking is the system's work.
                break;
        }
    }

    // --- effects ---

    @Override
    public boolean request() {
        boolean granted = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        Log.i(Embed.TAG, "app focus granted=" + granted);
        return granted;
    }

    @Override
    public void abandon() {
        audio.abandonAudioFocusRequest(request);
        Log.i(Embed.TAG, "app focus let go");
    }

    @Override
    public void pause() {
        callFront(instrumentation::callActivityOnPause);
    }

    @Override
    public void resume() {
        callFront(activity -> {
            instrumentation.callActivityOnResume(activity);
            // Its fragments, the video's among them, resume only here.
            Method post = Activity.class.getDeclaredMethod("onPostResume");
            post.setAccessible(true);
            post.invoke(activity);
        });
    }

    private interface ActivityCall {
        void on(Activity activity) throws ReflectiveOperationException;
    }

    /** Nothing to do when the system itself has the activity paused: its own onResume comes later. */
    private void callFront(ActivityCall call) {
        Activity activity = front.get();
        if (activity == null || !resumed || activity.isFinishing()) {
            return;
        }
        calling = true;
        try {
            call.on(activity);
        } catch (ReflectiveOperationException e) {
            Log.w(Embed.TAG, "TikTok's screen not resumed", e);
        } finally {
            calling = false;
        }
    }

    // --- activities ---

    @Override
    public void onActivityStarted(Activity activity) {
        guard(() -> {
            started++;
            if (started == 1) {
                gate.shown();
                audio.registerAudioPlaybackCallback(players, main);
                gate.playing(hasTikTokVideo(audio.getActivePlaybackConfigurations()));
            }
        });
    }

    @Override
    public void onActivityResumed(Activity activity) {
        if (!calling) {
            front = new WeakReference<>(activity);
            resumed = true;
        }
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (!calling && front.get() == activity) {
            resumed = false;
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        guard(() -> {
            started--;
            if (started == 0) {
                audio.unregisterAudioPlaybackCallback(players);
                gate.hidden();
            }
        });
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {}

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {}

    @Override
    public void onActivityDestroyed(Activity activity) {}

    /** Sound is not worth a crash of TikTok. */
    private static void guard(Runnable run) {
        try {
            run.run();
        } catch (Throwable t) {
            Log.w(Embed.TAG, "app focus failed", t);
        }
    }
}
