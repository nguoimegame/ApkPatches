package app.jaecoo.extension.youtube;

import android.annotation.TargetApi;
import android.app.Service;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.util.Log;
import android.view.Display;
import android.view.Gravity;
import android.view.SurfaceControlViewHost;
import android.view.SurfaceView;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.Closeable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;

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

/**
 * SPIKE (throwaway): draws a video player into a SurfaceControlViewHost for a host app (JLauncher).
 *
 * Streams come from the cast feature already in the app ({@code CastStreams.fetch}): the H.264 video
 * and AAC audio streams are proxied on 127.0.0.1 by its {@code CastStreamServer}, and a relocated
 * ExoPlayer (app.jaecoo.media3) plays both, in sync, into a SurfaceView inside the embedded view tree.
 *
 * Protocol (Messenger): host sends {@link #MSG_ATTACH} with data {hostToken (binder), displayId, width,
 * height, videoId} and replyTo; the service answers {@link #MSG_PACKAGE} with {surfacePackage}, then
 * {@link #MSG_STATUS} {text} as playback moves on. {@link #MSG_PLAY} {videoId} switches video.
 */
@TargetApi(Build.VERSION_CODES.R)
public final class EmbedPlayerService extends Service {

    private static final String TAG = "ApkPatches";

    static final int MSG_ATTACH = 1;
    static final int MSG_PACKAGE = 2;
    static final int MSG_STATUS = 3;
    static final int MSG_PLAY = 4;

    private static final String CAST = "app.morphe.extension.youtube.cast.";

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Messenger messenger = new Messenger(new Handler(Looper.getMainLooper(), this::onMessage));

    private SurfaceControlViewHost host;
    private SurfaceView video;
    private TextView status;
    private ExoPlayer player;
    private Object server;
    private Messenger client;
    private int generation;

    @Override
    public IBinder onBind(Intent intent) {
        return messenger.getBinder();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        release();
        return false;
    }

    @Override
    public void onDestroy() {
        release();
        super.onDestroy();
    }

    private boolean onMessage(Message msg) {
        try {
            Bundle data = msg.getData();
            if (msg.what == MSG_ATTACH) {
                client = msg.replyTo;
                attach(data.getBinder("hostToken"), data.getInt("displayId"), data.getInt("width"),
                        data.getInt("height"), data.getString("videoId"));
            } else if (msg.what == MSG_PLAY) {
                play(data.getString("videoId"));
            }
        } catch (Throwable t) {
            Log.e(TAG, "embed: message " + msg.what + " failed", t);
            status("Error: " + t);
        }
        return true;
    }

    private void attach(IBinder hostToken, int displayId, int width, int height, String videoId) throws RemoteException {
        release();
        Display display = getSystemService(DisplayManager.class).getDisplay(displayId);
        host = new SurfaceControlViewHost(this, display, hostToken);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        video = new SurfaceView(this);
        root.addView(video, new FrameLayout.LayoutParams(width, height, Gravity.CENTER));
        status = new TextView(this);
        status.setTextColor(Color.WHITE);
        status.setTextSize(18);
        status.setPadding(24, 24, 24, 24);
        status.setBackgroundColor(0x80000000);
        root.addView(status, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START));
        root.setOnClickListener(v -> togglePause());
        host.setView(root, width, height);

        player = new ExoPlayer.Builder(this).build();
        player.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(), true);
        // The head unit screen must not switch refresh rate for a card.
        player.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF);
        player.setVideoSurfaceView(video);
        player.addListener(new Player.Listener() {
            @Override
            public void onVideoSizeChanged(VideoSize size) {
                fit(size.width, size.height);
            }

            @Override
            public void onPlaybackStateChanged(int state) {
                Log.i(TAG, "embed: state " + state + " at " + player.getCurrentPosition());
            }

            @Override
            public void onRenderedFirstFrame() {
                Log.i(TAG, "embed: first frame");
                main.postDelayed(() -> status.setVisibility(View.GONE), 3000);
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                Log.e(TAG, "embed: player error", error);
                status("Player error: " + error.getErrorCodeName());
            }
        });
        tick();

        Message reply = Message.obtain(null, MSG_PACKAGE);
        Bundle b = new Bundle();
        b.putParcelable("surfacePackage", host.getSurfacePackage());
        reply.setData(b);
        client.send(reply);
        Log.i(TAG, "embed: attached " + width + "x" + height + " display=" + displayId);

        play(videoId);
    }

    private void play(String videoId) {
        if (player == null || videoId == null) return;
        player.stop();
        final int gen = ++generation;
        status("Fetching streams for " + videoId + "…");
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            try {
                String[] result = prepareStream(videoId);
                Log.i(TAG, "embed: streams ready in " + (System.currentTimeMillis() - t0) + " ms: " + result[1]);
                main.post(() -> {
                    if (gen == generation) startPlayer(result[0], result[2], result[1]);
                });
            } catch (Throwable t) {
                Throwable cause = t.getCause() != null ? t.getCause() : t;
                Log.e(TAG, "embed: stream fetch failed", cause);
                status("Stream fetch failed: " + cause);
            }
        }, "embed-fetch").start();
    }

    /** Returns {videoUrl, title, audioUrl}. Runs off the main thread (network). */
    private String[] prepareStream(String videoId) throws Exception {
        Class<?> utils = Class.forName("app.morphe.extension.shared.Utils");
        if (!(Boolean) utils.getMethod("isContextSet").invoke(null)) {
            utils.getMethod("setContext", android.content.Context.class).invoke(null, getApplicationContext());
        }

        Class<?> streamsCls = Class.forName(CAST + "CastStreams");
        Object streams = method(streamsCls, "fetch", String.class).invoke(null, videoId);
        Object videoStream = method(streamsCls, "progressiveVideo", int.class).invoke(streams, 720);
        Object audioStream = method(streamsCls, "progressiveAudio").invoke(streams);
        if (videoStream == null || audioStream == null) {
            throw new IllegalStateException("no H.264/AAC mp4 streams");
        }
        String userAgent = (String) field(streamsCls, "userAgent").get(streams);
        String title = (String) field(streamsCls, "title").get(streams);

        Class<?> streamCls = Class.forName(CAST + "CastStreams$Stream");
        Class<?> serverCls = Class.forName(CAST + "CastStreamServer");
        if (server == null) {
            InetAddress loopback = InetAddress.getByName("127.0.0.1");
            Constructor<?> sCtor = serverCls.getDeclaredConstructor(InetAddress.class, InetAddress.class);
            sCtor.setAccessible(true);
            server = sCtor.newInstance(loopback, loopback);
        }
        Class<?> sourceCls = Class.forName(CAST + "CastStreamServer$Source");
        Method streamSource = method(serverCls, "stream", streamCls, String.class);
        Method put = method(serverCls, "put", String.class, sourceCls);
        Method getUrl = method(serverCls, "getUrl", String.class);
        method(serverCls, "clear").invoke(server);
        put.invoke(server, "video.mp4", streamSource.invoke(null, videoStream, userAgent));
        put.invoke(server, "audio.mp4", streamSource.invoke(null, audioStream, userAgent));
        Log.i(TAG, "embed: video itag=" + field(streamCls, "itag").getInt(videoStream)
                + " " + field(streamCls, "height").getInt(videoStream) + "p, audio itag="
                + field(streamCls, "itag").getInt(audioStream));
        return new String[]{
                (String) getUrl.invoke(server, "video.mp4"),
                title,
                (String) getUrl.invoke(server, "audio.mp4"),
        };
    }

    private void startPlayer(String videoUrl, String audioUrl, String title) {
        if (player == null) return;
        ProgressiveMediaSource.Factory factory = new ProgressiveMediaSource.Factory(new DefaultHttpDataSource.Factory());
        player.setMediaSource(new MergingMediaSource(
                factory.createMediaSource(MediaItem.fromUri(videoUrl)),
                factory.createMediaSource(MediaItem.fromUri(audioUrl))));
        player.prepare();
        player.setPlayWhenReady(true);
        status(title);
    }

    private void tick() {
        main.postDelayed(() -> {
            ExoPlayer p = player;
            if (p == null) return;
            Log.i(TAG, "embed: pos " + p.getCurrentPosition() + "/" + p.getDuration()
                    + " playing=" + p.isPlaying() + " buffered=" + p.getBufferedPosition()
                    + " dropped=" + (p.getVideoDecoderCounters() == null ? -1 : p.getVideoDecoderCounters().droppedBufferCount));
            tick();
        }, 2000);
    }

    private void fit(int w, int h) {
        if (w == 0 || h == 0 || video == null || !(video.getParent() instanceof View)) return;
        View parent = (View) video.getParent();
        int pw = parent.getWidth();
        int ph = parent.getHeight();
        if (pw == 0 || ph == 0) return;
        float scale = Math.min(pw / (float) w, ph / (float) h);
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) video.getLayoutParams();
        lp.width = Math.round(w * scale);
        lp.height = Math.round(h * scale);
        video.setLayoutParams(lp);
    }

    private void togglePause() {
        if (player != null) player.setPlayWhenReady(!player.getPlayWhenReady());
    }

    private void status(String text) {
        main.post(() -> {
            if (status != null) {
                status.setVisibility(View.VISIBLE);
                status.setText(text);
            }
        });
        Messenger c = client;
        if (c == null) return;
        Message m = Message.obtain(null, MSG_STATUS);
        Bundle b = new Bundle();
        b.putString("text", text);
        m.setData(b);
        try {
            c.send(m);
        } catch (RemoteException ignored) {
            // host gone
        }
    }

    private void release() {
        generation++;
        if (player != null) {
            player.release();
            player = null;
        }
        if (server instanceof Closeable) {
            try {
                ((Closeable) server).close();
            } catch (Throwable ignored) {
                // closing anyway
            }
        }
        server = null;
        if (host != null) {
            host.release();
            host = null;
        }
    }

    private static Method method(Class<?> cls, String name, Class<?>... params) throws NoSuchMethodException {
        Method m = cls.getDeclaredMethod(name, params);
        m.setAccessible(true);
        return m;
    }

    private static Field field(Class<?> cls, String name) throws NoSuchFieldException {
        Field f = cls.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
