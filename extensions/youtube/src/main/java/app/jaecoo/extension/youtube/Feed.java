package app.jaecoo.extension.youtube;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The signed-in lists of the card: home and subscriptions, read from innertube {@code browse}
 * (ANDROID client) with the account's OAuth token. The first page of each list is cached on disk
 * (parsed videos only, never the raw response) and answers for 15 minutes. Blocking: call off the
 * main thread. Logs nothing about titles or tokens. The suggestions for a video ({@link #related}) and the
 * {@link #MUSIC} list are asked for without the account.
 */
final class Feed {

    static final String HOME = "FEwhat_to_watch";
    static final String SUBSCRIPTIONS = "FEsubscriptions";
    /** New music videos and the country's chart: not an innertube page, see {@link #music}. */
    static final String MUSIC = "music";
    /** YouTube's own Music channel. */
    private static final String MUSIC_CHANNEL = "UC-9-kyTW8ZkZNDHQJ6FgpwQ";

    static final long CACHE_MS = 15 * 60_000L;
    private static final String URL = "https://youtubei.googleapis.com/youtubei/v1/browse?prettyPrint=false";
    private static final String SEARCH_URL = "https://youtubei.googleapis.com/youtubei/v1/search?prettyPrint=false";
    private static final String NEXT_URL = "https://youtubei.googleapis.com/youtubei/v1/next?prettyPrint=false";
    /**
     * The client the suggestions and music are asked as: its reply is some 10 to 25 times smaller than the ANDROID
     * client's and lists plain video renderers. It takes no OAuth token.
     */
    private static final String MOBILE_WEB = "MWEB";
    private static final String MOBILE_WEB_VERSION = "2.20261201.00.00";
    /** What YouTube's own search box asks; for an empty query and an account it answers the search history. */
    private static final String SUGGEST_URL = "https://suggestqueries.google.com/complete/search?ds=yt&oe=UTF-8&xssi=t"
        + "&client=youtube-android-pb&q=";
    private static final int MAX_SUGGESTIONS = 20;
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
        /** POSTs [body], or GETs when it is null. */
        Response send(String url, byte[] body, Map<String, String> headers) throws IOException;
    }

    static final class Response {
        final int code;
        final byte[] bytes;

        Response(int code, byte[] bytes) {
            this.code = code;
            this.bytes = bytes;
        }

        Response(int code, String body) {
            this(code, body.getBytes(StandardCharsets.UTF_8));
        }

        String text() {
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    private final File cacheDir;
    private final String clientVersion;
    /** The language of the replies. The country is left out of every request: YouTube takes the network's. */
    private volatile String hl;
    private final TokenSource tokens;
    private final Transport transport;
    private final Clock clock;
    /** The last search history read, in memory only. */
    private volatile List<String> lastHistory = Collections.emptyList();

    /** The suggestions read last, in memory only. */
    private volatile Related lastRelated;

    Feed(File cacheDir, String clientVersion, String languageTag, TokenSource tokens, Transport transport,
         Clock clock) {
        this.cacheDir = cacheDir;
        this.clientVersion = clientVersion;
        this.hl = language(languageTag);
        this.tokens = tokens;
        this.transport = transport;
        this.clock = clock;
    }

    /** Replies from now on are in the language of [tag] (BCP 47); a list kept in another one is not used again. */
    void setLanguage(String tag) {
        String language = language(tag);
        if (!language.equals(hl)) {
            hl = language;
            lastRelated = null;
        }
    }

    /** The language of a BCP 47 [tag], English when it has none. */
    static String language(String tag) {
        String language = tag == null ? "" : tag.split("[-_,]", 2)[0];
        return language.isEmpty() || language.equals("und") ? "en" : language;
    }

    /** The first page of [browseId]: from the cache when it is under 15 minutes old and not [force]d. */
    FeedPage load(String browseId, boolean force) throws FeedError {
        if (!force) {
            Cached cached = readCache(browseId);
            if (cached != null && clock.now() - cached.time < CACHE_MS) {
                return cached.page;
            }
        }
        if (MUSIC.equals(browseId)) {
            return music();
        }
        FeedPage page = request(URL, browseKey(browseId));
        writeCache(browseId, page);
        return page;
    }

    /**
     * The new videos of YouTube's Music page, then the first chart it lists: the country's 100 top music videos of the
     * day. Without the chart the new videos do, but are not cached, so the next opening asks again.
     */
    private FeedPage music() throws FeedError {
        JSONObject channel = askMobileWeb(URL, browseKey(MUSIC_CHANNEL));
        List<FeedVideo> videos = new ArrayList<>(FeedParser.parse(channel).videos);
        String chart = FeedParser.firstPlaylist(channel);
        boolean whole = true;
        if (chart != null) {
            try {
                Set<String> seen = new HashSet<>();
                for (FeedVideo v : videos) {
                    seen.add(v.videoId);
                }
                for (FeedVideo v : FeedParser.playlist(askMobileWeb(NEXT_URL, new String[] {"playlistId", chart}))) {
                    if (seen.add(v.videoId)) {
                        videos.add(v);
                    }
                }
            } catch (FeedError e) {
                if (videos.isEmpty()) {
                    throw e;
                }
                whole = false;
            }
        }
        FeedPage page = new FeedPage(videos, null);
        if (whole) {
            writeCache(MUSIC, page);
        }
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

    /**
     * What YouTube suggests to watch after [videoId], without that video itself; one page. The last answer is kept, so
     * the queue and both surfaces' lists ask once per video unless [force]d.
     */
    FeedPage related(String videoId, boolean force) throws FeedError {
        FeedPage kept = force ? null : cachedRelated(videoId);
        if (kept != null) {
            return kept;
        }
        List<FeedVideo> videos = new ArrayList<>();
        for (FeedVideo v : FeedParser.parse(askMobileWeb(NEXT_URL, new String[] {"videoId", videoId})).videos) {
            if (!v.videoId.equals(videoId)) {
                videos.add(v);
            }
        }
        // The reply's continuation is not only the suggestions' (comments have one too): one page is enough.
        FeedPage page = new FeedPage(videos, null);
        lastRelated = new Related(videoId, page);
        return page;
    }

    /** The reply to an anonymous mobile browser; whatever goes wrong is a network error. */
    private JSONObject askMobileWeb(String url, String[] key) throws FeedError {
        try {
            Response response = send(url, mobileWebBody(key), null);
            if (response.code != 200) {
                throw new FeedError(EmbedContract.ERROR_NETWORK);
            }
            return new JSONObject(response.text());
        } catch (FeedError e) {
            throw e;
        } catch (Throwable t) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, t);
        }
    }

    /** The suggestions for [videoId] when they are the ones read last, or null. */
    FeedPage cachedRelated(String videoId) {
        Related last = lastRelated;
        return last != null && last.videoId.equals(videoId) ? last.page : null;
    }

    private static final class Related {
        final String videoId;
        final FeedPage page;

        Related(String videoId, FeedPage page) {
            this.videoId = videoId;
            this.page = page;
        }
    }

    /**
     * The account's latest search terms, newest first; empty when there are none (or YouTube's search history is
     * paused). The suggest server answers an expired token with an empty list and not with 401, so an empty list is
     * asked for once more with a new token.
     */
    List<String> searchHistory() throws FeedError {
        try {
            String token = tokens.token();
            List<String> terms = suggestOnce("", token);
            if (terms.isEmpty()) {
                tokens.invalidate(token);
                terms = suggestOnce("", tokens.token());
            }
            lastHistory = terms;
            return terms;
        } catch (FeedError e) {
            if (e.code == EmbedContract.ERROR_NOT_SIGNED_IN) {
                lastHistory = Collections.emptyList();
            }
            throw e;
        } catch (Throwable t) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, t);
        }
    }

    /** The history read last, to show at once while a new one loads. */
    List<String> lastSearchHistory() {
        return lastHistory;
    }

    /** What YouTube offers for the typed [query]: matching searches of the account first, then popular ones. */
    List<String> suggestions(String query) throws FeedError {
        try {
            return suggestOnce(query, tokens.token());
        } catch (FeedError e) {
            throw e;
        } catch (Throwable t) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, t);
        }
    }

    /** The terms of the last read history that contain [query], for when the server cannot be asked. */
    List<String> historyMatching(String query) {
        String q = query.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String term : lastHistory) {
            if (term.toLowerCase(Locale.ROOT).contains(q)) {
                out.add(term);
            }
        }
        return out;
    }

    private List<String> suggestOnce(String query, String token) throws FeedError {
        Response response = send(SUGGEST_URL + encode(query) + "&hl=" + hl, null, token);
        if (response.code == 401 || response.code == 403) {
            return Collections.emptyList();
        }
        if (response.code != 200) {
            throw new FeedError(EmbedContract.ERROR_NETWORK);
        }
        return SuggestParser.parse(response.bytes, MAX_SUGGESTIONS);
    }

    private static String encode(String query) throws FeedError {
        try {
            return URLEncoder.encode(query, "UTF-8");
        } catch (IOException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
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
        Response response = send(url, body, token);
        if (response.code == 401 || response.code == 403) {
            tokens.invalidate(token);
            response = send(url, body, tokens.token());
            if (response.code == 401 || response.code == 403) {
                throw new FeedError(EmbedContract.ERROR_NOT_SIGNED_IN);
            }
        }
        if (response.code != 200) {
            throw new FeedError(EmbedContract.ERROR_NETWORK);
        }
        try {
            return FeedParser.parse(new JSONObject(response.text()));
        } catch (JSONException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
    }

    /** As the account's YouTube app, or as an anonymous mobile browser when [token] is null. */
    private Response send(String url, byte[] body, String token) throws FeedError {
        Map<String, String> headers = new HashMap<>();
        if (body != null) {
            headers.put("Content-Type", "application/json; charset=utf-8");
        }
        if (token == null) {
            headers.put("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko)"
                + " Chrome/140.0.0.0 Mobile Safari/537.36");
        } else {
            headers.put("User-Agent", "com.google.android.youtube/" + clientVersion + " (Linux; U; Android 11) gzip");
            headers.put("Authorization", "Bearer " + token);
        }
        try {
            return transport.send(url, body, headers);
        } catch (IOException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
    }

    private byte[] body(String[] key) throws FeedError {
        try {
            return body(new JSONObject()
                .put("clientName", "ANDROID")
                .put("clientVersion", clientVersion)
                .put("androidSdkVersion", SDK), key);
        } catch (JSONException e) {
            throw new FeedError(EmbedContract.ERROR_NETWORK, e);
        }
    }

    private byte[] mobileWebBody(String[] key) throws JSONException {
        return body(new JSONObject()
            .put("clientName", MOBILE_WEB)
            .put("clientVersion", MOBILE_WEB_VERSION), key);
    }

    private byte[] body(JSONObject client, String[] key) throws JSONException {
        client.put("hl", hl);
        return new JSONObject()
            .put("context", new JSONObject().put("client", client))
            .put(key[0], key[1])
            .toString()
            .getBytes(StandardCharsets.UTF_8);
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
            if (!hl.equals(root.optString("hl"))) {
                return null;
            }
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
                .put("hl", hl)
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
