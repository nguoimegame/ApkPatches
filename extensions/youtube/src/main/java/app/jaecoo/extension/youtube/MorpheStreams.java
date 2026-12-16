package app.jaecoo.extension.youtube;

import android.content.Context;
import android.util.Log;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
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
    private static final String SHARED = "app.morphe.extension.shared.";
    private static final int MAX_HEIGHT = 720;
    private static final int PROBE_TIMEOUT_MS = 8_000;
    private static volatile Object lastWorkingFallbackClient;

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

        // When a previous video already found a working fallback client after HTTP 403, try it
        // first so subsequent videos do not pay for a doomed CastStreams + probe roundtrip.
        Object cachedClient = lastWorkingFallbackClient;
        if (cachedClient != null) {
            Streams cached = fetchWithClient(videoId, cachedClient);
            if (cached != null) {
                Log.i(Embed.TAG, "stream ready via cached fallback " + cachedClient);
                return cached;
            }
            lastWorkingFallbackClient = null;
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
            Streams primary = new Streams(source(streamCls, video), source(streamCls, audio), userAgent,
                title == null ? "" : title);
            int videoCode = probeChunk(primary.video, primary.userAgent, "video");
            int audioCode = probeChunk(primary.audio, primary.userAgent, "audio");
            Log.i(Embed.TAG, "primary probe video=" + videoCode + " audio=" + audioCode);
            if (!isPlayableStatus(videoCode) || !isPlayableStatus(audioCode)) {
                Log.w(Embed.TAG, "primary stream rejected (v=" + videoCode + " a=" + audioCode + "), trying fallback clients");
                Streams fallback = fetchFallbackAfter403(videoId, primary.userAgent);
                if (fallback != null) {
                    return fallback;
                }
            }
            return primary;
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

    private static boolean isPlayableStatus(int code) {
        return code == HttpURLConnection.HTTP_OK || code == HttpURLConnection.HTTP_PARTIAL;
    }

    /** Probes the exact first chunk range StreamDataSource will request; returns HTTP status or 0. */
    private static int probeChunk(Source source, String userAgent, String kind) {
        long end = source.contentLength > 0 ? Math.min(StreamDataSource.CHUNK_BYTES, source.contentLength) - 1 : 0;
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(source.url).openConnection();
            conn.setConnectTimeout(PROBE_TIMEOUT_MS);
            conn.setReadTimeout(PROBE_TIMEOUT_MS);
            conn.setInstanceFollowRedirects(true);
            if (userAgent != null && !userAgent.isEmpty()) {
                conn.setRequestProperty("User-Agent", userAgent);
            }
            conn.setRequestProperty("Range", "bytes=0-" + end);
            return conn.getResponseCode();
        } catch (IOException | RuntimeException e) {
            Log.w(Embed.TAG, "probe " + kind + " failed: " + e.getClass().getSimpleName());
            return 0;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * When CastStreams' default client returns HTTP 403 on googlevideo.com, tries the remaining
     * clients in BaseInAppDownloadsPatch.DOWNLOAD_CLIENTS one by one until a client returns 200/206.
     */
    static Streams fetchFallbackAfter403(String videoId, String failedUserAgent) {
        try {
            Class<?> downloadsCls = Class.forName(SHARED + "patches.BaseInAppDownloadsPatch");
            List<?> allClients = (List<?>) field(downloadsCls, "DOWNLOAD_CLIENTS").get(null);
            if (allClients == null || allClients.isEmpty()) {
                return null;
            }
            Class<?> clientTypeCls = Class.forName(SHARED + "spoof.ClientType");
            Method getUserAgent = clientTypeCls.getMethod("getUserAgent");
            List<Object> ordered = new ArrayList<>();
            Object cached = lastWorkingFallbackClient;
            if (cached != null && allClients.contains(cached)) {
                ordered.add(cached);
            }
            for (Object c : allClients) {
                if (c != null && !ordered.contains(c)) {
                    String ua = (String) getUserAgent.invoke(c);
                    if (failedUserAgent == null || !failedUserAgent.equals(ua)) {
                        ordered.add(c);
                    }
                }
            }
            for (Object client : ordered) {
                Streams candidate = fetchWithClient(videoId, client);
                if (candidate != null) {
                    lastWorkingFallbackClient = client;
                    Log.i(Embed.TAG, "fallback stream ready via " + client);
                    return candidate;
                }
            }
        } catch (Throwable t) {
            Log.w(Embed.TAG, "fallback client lookup unavailable", t);
        }
        return null;
    }

    /** Fetches streams via a single Morphe ClientType and verifies both video and audio first chunks. */
    private static Streams fetchWithClient(String videoId, Object client) {
        try {
            Class<?> clientTypeCls = Class.forName(SHARED + "spoof.ClientType");
            Method getUserAgent = clientTypeCls.getMethod("getUserAgent");
            Class<?> reqCls = Class.forName(SHARED + "spoof.requests.StreamingDataRequest");
            Method fetchReq = reqCls.getMethod("fetchRequestForDownload", String.class, List.class, clientTypeCls);
            Method getStream = reqCls.getMethod("getStream");
            Class<?> prCls = Class.forName(SHARED + "innertube.PlayerResponseOuterClass$PlayerResponse");
            Method parseFrom = prCls.getMethod("parseFrom", byte[].class);

            Object req = fetchReq.invoke(null, videoId, Collections.singletonList(client), client);
            if (req == null) {
                return null;
            }
            Object streamData = getStream.invoke(req);
            if (streamData == null) {
                return null;
            }
            byte[] raw = (byte[]) streamData.getClass().getMethod("streamingData").invoke(streamData);
            if (raw == null || raw.length == 0) {
                return null;
            }
            Object usedClient = streamData.getClass().getMethod("client").invoke(streamData);
            String ua = usedClient == null ? null : (String) getUserAgent.invoke(usedClient);
            Streams candidate = parsePlayerResponse(parseFrom.invoke(null, (Object) raw), ua);
            if (candidate == null) {
                return null;
            }
            int vCode = probeChunk(candidate.video, candidate.userAgent, "fb-video");
            int aCode = probeChunk(candidate.audio, candidate.userAgent, "fb-audio");
            if (isPlayableStatus(vCode) && isPlayableStatus(aCode)) {
                return candidate;
            }
            Log.w(Embed.TAG, "fallback client " + usedClient + " returned HTTP v=" + vCode + " a=" + aCode);
        } catch (Throwable t) {
            Log.w(Embed.TAG, "fallback client " + client + " failed", t);
        }
        return null;
    }

    private static Streams parsePlayerResponse(Object playerResponse, String userAgent)
        throws ReflectiveOperationException {
        Object streamingData = playerResponse.getClass().getMethod("getStreamingData").invoke(playerResponse);
        if (streamingData == null) {
            return null;
        }
        List<?> formats = (List<?>) streamingData.getClass().getMethod("getAdaptiveFormatsList").invoke(streamingData);
        if (formats == null || formats.isEmpty()) {
            return null;
        }
        List<Object> videoCandidates = new ArrayList<>();
        Object bestAudio = null;
        int bestAudioBitrate = -1;
        for (Object f : formats) {
            Class<?> fc = f.getClass();
            String url = (String) fc.getMethod("getUrl").invoke(f);
            long len = (Long) fc.getMethod("getContentLength").invoke(f);
            String mime = (String) fc.getMethod("getMimeType").invoke(f);
            if (url == null || url.isEmpty() || len <= 0 || mime == null) {
                continue;
            }
            if (mime.startsWith("video/mp4") && mime.contains("avc1")) {
                videoCandidates.add(f);
            } else if (mime.startsWith("audio/mp4") && mime.contains("mp4a") && !url.contains("drc=1")) {
                int bitrate = (Integer) fc.getMethod("getBitrate").invoke(f);
                if (bitrate > bestAudioBitrate) {
                    bestAudioBitrate = bitrate;
                    bestAudio = f;
                }
            }
        }
        if (videoCandidates.isEmpty() || bestAudio == null) {
            return null;
        }
        int[] heights = new int[videoCandidates.size()];
        int[] rates = new int[videoCandidates.size()];
        for (int i = 0; i < heights.length; i++) {
            Object v = videoCandidates.get(i);
            heights[i] = (Integer) v.getClass().getMethod("getHeight").invoke(v);
            rates[i] = (Integer) v.getClass().getMethod("getFps").invoke(v);
        }
        int idx = StreamChoice.pick(heights, rates, MAX_HEIGHT);
        if (idx < 0) {
            return null;
        }
        Object chosenVideo = videoCandidates.get(idx);
        String title = "";
        Object details = playerResponse.getClass().getMethod("getVideoDetails").invoke(playerResponse);
        if (details != null) {
            String t = (String) details.getClass().getMethod("getTitle").invoke(details);
            if (t != null) {
                title = t;
            }
        }
        Source videoSource = new Source(
            (String) chosenVideo.getClass().getMethod("getUrl").invoke(chosenVideo),
            (Long) chosenVideo.getClass().getMethod("getContentLength").invoke(chosenVideo));
        Source audioSource = new Source(
            (String) bestAudio.getClass().getMethod("getUrl").invoke(bestAudio),
            (Long) bestAudio.getClass().getMethod("getContentLength").invoke(bestAudio));
        return new Streams(videoSource, audioSource, userAgent, title);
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
