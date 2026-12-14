package app.jaecoo.extension.youtube;

import android.content.Context;
import android.util.Log;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * The video's H.264 and AAC streams, through the cast code already in the app
 * ({@code app.morphe.extension.youtube.cast.CastStreams}). Only its stream list is used: the player
 * reads the urls itself ({@link StreamDataSource}), because the app's cast server refuses to serve
 * this device since Morphe 2.6.0. The class is package-private and may change with a new build, so
 * everything here is reflection; any mismatch is {@link UnsupportedBuild}, never a crash. Every
 * member looked up here must be in YOUTUBE_REQUIRED_* of tools/upstream.py.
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
        /** A {@link PlaybackFailure} code. */
        final int detail;

        Unavailable(String message, int detail, Throwable cause) {
            super(message, cause);
            this.detail = detail;
        }
    }

    /** One stream: its url and its size in bytes. */
    static final class Source {
        final String url;
        final long contentLength;

        Source(String url, long contentLength) {
            this.url = url;
            this.contentLength = contentLength;
        }
    }

    static final class Streams {
        final Source video;
        final Source audio;
        final String userAgent;
        final String title;

        Streams(Source video, Source audio, String userAgent, String title) {
            this.video = video;
            this.audio = audio;
            this.userAgent = userAgent;
            this.title = title;
        }
    }

    private MorpheStreams() {}

    /** Blocking (network): call off the main thread. */
    static Streams fetch(Context context, String videoId) throws UnsupportedBuild, Unavailable {
        Class<?> streamsCls;
        Class<?> streamCls;
        Method fetch;
        try {
            Class<?> utils = Class.forName("app.morphe.extension.shared.Utils");
            if (!(Boolean) utils.getMethod("isContextSet").invoke(null)) {
                utils.getMethod("setContext", Context.class).invoke(null, context.getApplicationContext());
            }
            streamsCls = Class.forName(CAST + "CastStreams");
            streamCls = Class.forName(CAST + "CastStreams$Stream");
            fetch = method(streamsCls, "fetch", String.class);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new UnsupportedBuild(e);
        }

        Object streams;
        try {
            streams = fetch.invoke(null, videoId);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            String why = cause == null ? null : cause.getMessage();
            throw new Unavailable("fetch failed", PlaybackFailure.ofFetch(why, dnsWorks()), cause);
        } catch (ReflectiveOperationException e) {
            throw new UnsupportedBuild(e);
        }
        if (streams == null) {
            throw new Unavailable("no streams", PlaybackFailure.FETCH_OTHER, null);
        }

        try {
            Object video = pickVideo(streamsCls, streamCls, streams);
            Object audio = method(streamsCls, "progressiveAudio").invoke(streams);
            if (video == null || audio == null) {
                throw new Unavailable("no H.264/AAC mp4 streams", PlaybackFailure.FETCH_NO_CODEC, null);
            }
            String userAgent = (String) field(streamsCls, "userAgent").get(streams);
            String title = (String) field(streamsCls, "title").get(streams);
            Log.i(Embed.TAG, "streams video=" + field(streamCls, "height").getInt(video) + "p"
                + field(streamCls, "fps").getInt(video));
            return new Streams(source(streamCls, video), source(streamCls, audio), userAgent,
                title == null ? "" : title);
        } catch (Unavailable e) {
            throw e;
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new UnsupportedBuild(e);
        }
    }

    /** If the host the app asks for streams resolves now. */
    private static boolean dnsWorks() {
        try {
            InetAddress.getByName("youtubei.googleapis.com");
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static Source source(Class<?> streamCls, Object stream) throws ReflectiveOperationException {
        return new Source((String) field(streamCls, "url").get(stream),
            field(streamCls, "contentLength").getLong(stream));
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
