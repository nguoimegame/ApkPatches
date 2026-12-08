package app.jaecoo.extension.youtube;

import android.content.Context;
import android.util.Log;
import java.io.Closeable;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * The video's H.264 and AAC streams, through the cast code already in the app
 * ({@code app.morphe.extension.youtube.cast}): {@code CastStreams.fetch} reads them, and its
 * {@code CastStreamServer} proxies them on 127.0.0.1 so a player can open plain http URLs. Those
 * classes are package-private and may change with a new build, so everything here is reflection;
 * any mismatch is {@link UnsupportedBuild}, never a crash.
 */
final class MorpheStreams {

    private static final String CAST = "app.morphe.extension.youtube.cast.";
    private static final int MAX_HEIGHT = 720;

    /** The reflection into the app's cast classes failed: this YouTube build is not supported. */
    static final class UnsupportedBuild extends Exception {
        UnsupportedBuild(Throwable cause) {
            super(cause);
        }
    }

    /** The video has no playable H.264/AAC streams (restricted, removed, live...). */
    static final class Unavailable extends Exception {
        Unavailable(String message, Throwable cause) {
            super(message, cause);
        }
    }

    static final class Streams {
        final String videoUrl;
        final String audioUrl;
        final String title;

        Streams(String videoUrl, String audioUrl, String title) {
            this.videoUrl = videoUrl;
            this.audioUrl = audioUrl;
            this.title = title;
        }
    }

    private Object server;

    /** Blocking (network): call off the main thread. Only one video is served at a time. */
    synchronized Streams fetch(Context context, String videoId) throws UnsupportedBuild, Unavailable {
        Class<?> streamsCls;
        Class<?> streamCls;
        Class<?> serverCls;
        Class<?> sourceCls;
        Method fetch;
        try {
            Class<?> utils = Class.forName("app.morphe.extension.shared.Utils");
            if (!(Boolean) utils.getMethod("isContextSet").invoke(null)) {
                utils.getMethod("setContext", Context.class).invoke(null, context.getApplicationContext());
            }
            streamsCls = Class.forName(CAST + "CastStreams");
            streamCls = Class.forName(CAST + "CastStreams$Stream");
            serverCls = Class.forName(CAST + "CastStreamServer");
            sourceCls = Class.forName(CAST + "CastStreamServer$Source");
            fetch = method(streamsCls, "fetch", String.class);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new UnsupportedBuild(e);
        }

        Object streams;
        try {
            streams = fetch.invoke(null, videoId);
        } catch (InvocationTargetException e) {
            throw new Unavailable("fetch failed", e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new UnsupportedBuild(e);
        }
        if (streams == null) {
            throw new Unavailable("no streams", null);
        }

        try {
            Object video = pickVideo(streamsCls, streamCls, streams);
            Object audio = method(streamsCls, "progressiveAudio").invoke(streams);
            if (video == null || audio == null) {
                throw new Unavailable("no H.264/AAC mp4 streams", null);
            }
            String userAgent = (String) field(streamsCls, "userAgent").get(streams);
            String title = (String) field(streamsCls, "title").get(streams);
            if (server == null) {
                InetAddress loopback = InetAddress.getByName("127.0.0.1");
                Constructor<?> ctor = serverCls.getDeclaredConstructor(InetAddress.class, InetAddress.class);
                ctor.setAccessible(true);
                server = ctor.newInstance(loopback, loopback);
            }
            Method source = method(serverCls, "stream", streamCls, String.class);
            Method put = method(serverCls, "put", String.class, sourceCls);
            Method url = method(serverCls, "getUrl", String.class);
            method(serverCls, "clear").invoke(server);
            put.invoke(server, "video.mp4", source.invoke(null, video, userAgent));
            put.invoke(server, "audio.mp4", source.invoke(null, audio, userAgent));
            Log.i(Embed.TAG, "streams video=" + field(streamCls, "height").getInt(video) + "p"
                + field(streamCls, "fps").getInt(video));
            return new Streams((String) url.invoke(server, "video.mp4"), (String) url.invoke(server, "audio.mp4"),
                title == null ? "" : title);
        } catch (Unavailable e) {
            throw e;
        } catch (java.io.IOException e) {
            throw new Unavailable("proxy failed", e);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new UnsupportedBuild(e);
        }
    }

    /** Stops serving the current video. */
    synchronized void clear() {
        if (server == null) {
            return;
        }
        try {
            method(server.getClass(), "clear").invoke(server);
        } catch (Throwable ignored) {
            // Nothing is served after close() anyway.
        }
    }

    synchronized void close() {
        if (server instanceof Closeable) {
            try {
                ((Closeable) server).close();
            } catch (Throwable ignored) {
                // closing anyway
            }
        }
        server = null;
    }

    /** The H.264 mp4 video stream {@link StreamChoice} picks; the app's own pick when the list cannot be read. */
    private static Object pickVideo(Class<?> streamsCls, Class<?> streamCls, Object streams)
        throws ReflectiveOperationException {
        try {
            List<?> all = (List<?>) field(streamsCls, "streams").get(streams);
            Method isVideo = method(streamCls, "isVideo");
            Method isMp4 = method(streamCls, "isMp4");
            Method isH264 = method(streamCls, "isH264");
            Field height = field(streamCls, "height");
            Field fps = field(streamCls, "fps");
            List<Object> candidates = new ArrayList<>();
            for (Object s : all) {
                if ((Boolean) isVideo.invoke(s) && (Boolean) isMp4.invoke(s) && (Boolean) isH264.invoke(s)) {
                    candidates.add(s);
                }
            }
            int[] heights = new int[candidates.size()];
            int[] rates = new int[candidates.size()];
            for (int i = 0; i < heights.length; i++) {
                heights[i] = height.getInt(candidates.get(i));
                rates[i] = fps.getInt(candidates.get(i));
            }
            int index = StreamChoice.pick(heights, rates, MAX_HEIGHT);
            if (index >= 0) {
                return candidates.get(index);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.w(Embed.TAG, "stream list unreadable, using the app's pick");
        }
        return method(streamsCls, "progressiveVideo", int.class).invoke(streams, MAX_HEIGHT);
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
