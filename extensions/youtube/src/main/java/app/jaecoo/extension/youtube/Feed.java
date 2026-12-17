package app.jaecoo.extension.youtube;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The signed-in lists of the card: home and subscriptions, read from innertube {@code browse}
 * (ANDROID client) with the account's OAuth token. The first page of each list is cached on disk
 * (parsed videos only, never the raw response) and answers for 15 minutes. Blocking: call off the
 * main thread. Logs nothing about titles or tokens.
 */
final class Feed {

    static final String HOME = "FEwhat_to_watch";
    static final String SUBSCRIPTIONS = "FEsubscriptions";

    static final long CACHE_MS = 15 * 60_000L;
    private static final String URL = "https://youtubei.googleapis.com/youtubei/v1/browse?prettyPrint=false";
    private static final String SEARCH_URL = "https://youtubei.googleapis.com/youtubei/v1/search?prettyPrint=false";
    private static final int SDK = 30;

    /** The account's OAuth token for YouTube. */
    interface TokenSource {
        String token() throws FeedError;

        void invalidate(String token);
    }

    /** Wall-clock milliseconds (java.util.function needs API 24; YouTube's floor is lower for lint). */
    interface Clock {
        long now();
    }

    interface Transport {
        Response post(String url, byte[] body, Map<String, String> headers) throws IOException;
    }

    static final class Response {
        final int code;
        final String body;

        Response(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private final File cacheDir;
    private final String clientVersion;
    private final String hl;
    private final String gl;
    private final TokenSource tokens;
    private final Transport transport;
    private final Clock clock;

    Feed(File cacheDir, String clientVersion, String hl, String gl, TokenSource tokens, Transport transport,
         Clock clock) {
        this.cacheDir = cacheDir;
        this.clientVersion = clientVersion;
        this.hl = hl;
        this.gl = gl;
        this.tokens = tokens;
        this.transport = transport;
        this.clock = clock;
    }

    /** The first page of [browseId]: from the cache when it is under 15 minutes old and not [force]d. */
    FeedPage load(String browseId, boolean force) throws FeedError {
        if (!force) {
            Cached cached = readCache(browseId);
            if (cached != null && clock.now() - cached.time < CACHE_MS) {
                return cached.page;
            }
        }
        FeedPage page = request(URL, browseKey(browseId));
        writeCache(browseId, page);
        return page;
    }

    /** The page after [continuation]; not cached. */
    FeedPage more(String continuation) throws FeedError {
        return request(URL, continuationKey(continuation));
    }

    /** The first page of results for [query]; not cached. */
    FeedPage search(String query) throws FeedError {
        return request(SEARCH_URL, new String[] {"query", query});
    }

    /** The page after [continuation] of a search. */
    FeedPage moreSearch(String continuation) throws FeedError {
        return request(SEARCH_URL, continuationKey(continuation));
    }

    /** The last first page of [browseId] whatever its age, or null. */
    FeedPage cached(String browseId) {
        Cached cached = readCache(browseId);
        return cached == null ? null : cached.page;
    }

    private static String[] browseKey(String browseId) {
        return new String[] {"browseId", browseId};
    }

    private static String[] continuationKey(String token) {
        return new String[] {"continuation", token};
    }

    /** Any unexpected failure (a runtime error from the connection, no memory for a huge reply) is a network error, never a crash. */
    private FeedPage request(String url, String[] key) throws FeedError {
        try {
            return requestOnce(url, key);
        } catch (FeedError e) {
            throw e;
        } catch (Throwable t) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, t);
        }
    }

    private FeedPage requestOnce(String url, String[] key) throws FeedError {
        byte[] body = body(key);
        String token = tokens.token();
        Response response = post(url, body, token);
        if (response.code == 401 || response.code == 403) {
            tokens.invalidate(token);
            response = post(url, body, tokens.token());
            if (response.code == 401 || response.code == 403) {
                throw new FeedError(EmbedContract.ERROR_NOT_SIGNED_IN);
            }
        }
        if (response.code != 200) {
            throw new FeedError(EmbedContract.ERROR_NETWORK);
        }
        try {
            return FeedParser.parse(new JSONObject(response.body));
        } catch (JSONException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
    }

    private Response post(String url, byte[] body, String token) throws FeedError {
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("User-Agent", "com.google.android.youtube/" + clientVersion + " (Linux; U; Android 11) gzip");
        headers.put("Authorization", "Bearer " + token);
        try {
            return transport.post(url, body, headers);
        } catch (IOException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
    }

    private byte[] body(String[] key) throws FeedError {
        try {
            JSONObject client = new JSONObject()
                .put("clientName", "ANDROID")
                .put("clientVersion", clientVersion)
                .put("androidSdkVersion", SDK)
                .put("hl", hl)
                .put("gl", gl);
            return new JSONObject()
                .put("context", new JSONObject().put("client", client))
                .put(key[0], key[1])
                .toString()
                .getBytes(StandardCharsets.UTF_8);
        } catch (JSONException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
    }

    // --- cache ---

    private static final class Cached {
        final long time;
        final FeedPage page;

        Cached(long time, FeedPage page) {
            this.time = time;
            this.page = page;
        }
    }

    private File cacheFile(String browseId) {
        return new File(cacheDir, "jaecoo_feed_" + browseId + ".json");
    }

    private Cached readCache(String browseId) {
        File file = cacheFile(browseId);
        if (!file.isFile()) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(readText(file));
            JSONArray array = root.getJSONArray("videos");
            List<FeedVideo> videos = new ArrayList<>();
            for (int i = 0; i < array.length(); i++) {
                JSONObject v = array.getJSONObject(i);
                videos.add(new FeedVideo(v.getString("id"), v.optString("title"), v.optString("channel"),
                    v.optString("length"), v.optString("published"), v.optString("thumb")));
            }
            String next = root.isNull("next") ? null : root.optString("next", null);
            return new Cached(root.getLong("time"), new FeedPage(videos, next));
        } catch (IOException | JSONException e) {
            return null;
        }
    }

    private static String readText(File file) throws IOException {
        try (FileInputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            int n;
            while ((n = in.read(chunk)) != -1) {
                out.write(chunk, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private void writeCache(String browseId, FeedPage page) {
        try {
            JSONArray array = new JSONArray();
            for (FeedVideo v : page.videos) {
                array.put(new JSONObject()
                    .put("id", v.videoId)
                    .put("title", v.title)
                    .put("channel", v.channel)
                    .put("length", v.length)
                    .put("published", v.published)
                    .put("thumb", v.thumbUrl));
            }
            JSONObject root = new JSONObject()
                .put("time", clock.now())
                .put("next", page.continuation == null ? JSONObject.NULL : page.continuation)
                .put("videos", array);
            File file = cacheFile(browseId);
            File part = new File(cacheDir, file.getName() + ".part");
            try (OutputStream out = new FileOutputStream(part)) {
                out.write(root.toString().getBytes(StandardCharsets.UTF_8));
            }
            if (!part.renameTo(file)) {
                file.delete();
                part.renameTo(file);
            }
        } catch (IOException | JSONException e) {
            // A missing cache only costs a reload.
        }
    }
}
