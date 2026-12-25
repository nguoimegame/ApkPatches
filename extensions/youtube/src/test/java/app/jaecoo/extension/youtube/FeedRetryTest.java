package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class FeedRetryTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final Deque<Object> replies = new ArrayDeque<>();
    private final List<String> urls = new ArrayList<>();
    private final List<String> authHeaders = new ArrayList<>();
    private final List<String> invalidated = new ArrayList<>();
    private int tokenNumber;
    private long now = 1_000_000L;
    private File cacheDir;
    private String home;

    private final Feed.TokenSource tokens = new Feed.TokenSource() {
        @Override
        public String token() {
            tokenNumber++;
            return "tok" + tokenNumber;
        }

        @Override
        public void invalidate(String token) {
            invalidated.add(token);
        }
    };

    private final Feed.Transport transport = (url, body, headers) -> {
        urls.add(url);
        authHeaders.add(headers.get("Authorization"));
        Object next = replies.poll();
        if (next instanceof IOException) {
            throw (IOException) next;
        }
        if (next instanceof RuntimeException) {
            throw (RuntimeException) next;
        }
        if (next instanceof Error) {
            throw (Error) next;
        }
        return (Feed.Response) next;
    };

    @Before
    public void setUp() throws Exception {
        cacheDir = tmp.newFolder("cache");
        InputStream in = getClass().getClassLoader().getResourceAsStream("home.json");
        home = new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }

    private Feed feed() {
        return new Feed(cacheDir, "21.35.448", "vi", tokens, transport, () -> now);
    }

    @Test
    public void unauthorizedOnceRefreshesTheTokenAndRetries() throws Exception {
        replies.add(new Feed.Response(401, ""));
        replies.add(new Feed.Response(200, home));
        FeedPage page = feed().load(Feed.HOME, false);
        assertEquals(2, page.videos.size());
        assertEquals(List.of("tok1"), invalidated);
        assertEquals(List.of("Bearer tok1", "Bearer tok2"), authHeaders);
    }

    @Test
    public void unauthorizedTwiceIsNotSignedIn() {
        replies.add(new Feed.Response(401, ""));
        replies.add(new Feed.Response(401, ""));
        try {
            feed().load(Feed.HOME, false);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NOT_SIGNED_IN, e.code);
        }
        assertEquals(2, authHeaders.size());
    }

    @Test
    public void ioFailureIsNetwork() {
        replies.add(new IOException("offline"));
        try {
            feed().load(Feed.HOME, false);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NETWORK, e.code);
        }
    }

    @Test
    public void anUnexpectedRuntimeFailureIsNetworkNotACrash() {
        replies.add(new IllegalStateException("bad connection state"));
        try {
            feed().load(Feed.HOME, true);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NETWORK, e.code);
        }
    }

    @Test
    public void runningOutOfMemoryOnAHugeReplyIsNetworkNotACrash() {
        replies.add(new OutOfMemoryError("huge reply"));
        try {
            feed().more("cont");
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NETWORK, e.code);
        }
    }

    @Test
    public void serverErrorIsNetwork() {
        replies.add(new Feed.Response(500, ""));
        try {
            feed().load(Feed.HOME, false);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NETWORK, e.code);
        }
    }

    @Test
    public void freshCacheAnswersWithoutTheNetwork() throws Exception {
        replies.add(new Feed.Response(200, home));
        feed().load(Feed.HOME, false);
        now += 14 * 60_000L;
        FeedPage again = feed().load(Feed.HOME, false);
        assertEquals(2, again.videos.size());
        assertEquals("AAAAAAAAAA1", again.videos.get(0).videoId);
        assertEquals("NEXT_HOME", again.continuation);
        assertEquals(1, authHeaders.size());
    }

    @Test
    public void staleCacheOrForceGoesToTheNetwork() throws Exception {
        replies.add(new Feed.Response(200, home));
        replies.add(new Feed.Response(200, home));
        replies.add(new Feed.Response(200, home));
        feed().load(Feed.HOME, false);
        feed().load(Feed.HOME, true);
        now += 16 * 60_000L;
        feed().load(Feed.HOME, false);
        assertEquals(3, authHeaders.size());
    }

    @Test
    public void cachedShowsTheLastListWhateverItsAge() throws Exception {
        assertEquals(null, feed().cached(Feed.SUBSCRIPTIONS));
        replies.add(new Feed.Response(200, home));
        feed().load(Feed.SUBSCRIPTIONS, false);
        now += 24 * 60 * 60_000L;
        assertEquals(2, feed().cached(Feed.SUBSCRIPTIONS).videos.size());
        assertTrue(feed().cached(Feed.HOME) == null);
    }

    @Test
    public void notSignedInTokenIsReportedAsIs() {
        Feed f = new Feed(cacheDir, "21.35.448", "vi", new Feed.TokenSource() {
            @Override
            public String token() throws FeedError {
                throw new FeedError(EmbedContract.ERROR_NOT_SIGNED_IN);
            }

            @Override
            public void invalidate(String token) {}
        }, transport, () -> now);
        try {
            f.load(Feed.HOME, false);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NOT_SIGNED_IN, e.code);
        }
        assertTrue(authHeaders.isEmpty());
    }

    private static Feed.Response history(String... terms) {
        return new Feed.Response(200, SuggestParserTest.reply(terms));
    }

    @Test
    public void searchHistoryIsReadWithTheAccountsToken() throws Exception {
        replies.add(history("mới", "cũ"));
        Feed feed = feed();
        assertTrue(feed.lastSearchHistory().isEmpty());
        assertEquals(java.util.Arrays.asList("mới", "cũ"), feed.searchHistory());
        assertEquals(java.util.Arrays.asList("mới", "cũ"), feed.lastSearchHistory());
        assertEquals(java.util.Arrays.asList("Bearer tok1"), authHeaders);
        assertTrue(invalidated.isEmpty());
    }

    @Test
    public void anEmptySearchHistoryIsAskedForOnceMoreWithANewToken() throws Exception {
        replies.add(history());
        replies.add(history("a"));
        assertEquals(java.util.Arrays.asList("a"), feed().searchHistory());
        assertEquals(java.util.Arrays.asList("tok1"), invalidated);

        replies.add(history());
        replies.add(history());
        assertTrue(feed().searchHistory().isEmpty());
        assertTrue(replies.isEmpty());
    }

    @Test
    public void typedTextIsAskedForEncodedAndOnlyOnce() throws Exception {
        replies.add(history());
        assertTrue(feed().suggestions("nhạc & rock").isEmpty());
        assertEquals(1, urls.size());
        assertTrue(urls.get(0), urls.get(0).contains("&q=nh%E1%BA%A1c+%26+rock&hl=vi"));
        assertFalse(urls.get(0), urls.get(0).contains("gl="));
        assertTrue(invalidated.isEmpty());
    }

    @Test
    public void theLastHistoryIsSearchedWithoutTheServer() throws Exception {
        replies.add(history("Nhạc trẻ", "tin tức", "karaoke nhạc vàng"));
        Feed feed = feed();
        feed.searchHistory();
        assertEquals(java.util.Arrays.asList("Nhạc trẻ", "karaoke nhạc vàng"), feed.historyMatching("nhạc"));
        assertTrue(feed.historyMatching("xyz").isEmpty());
    }

    @Test
    public void aFailedSearchHistoryKeepsTheLastOne() throws Exception {
        Feed feed = feed();
        replies.add(history("a"));
        feed.searchHistory();
        for (Object bad : new Object[] {new IOException("down"), new Feed.Response(500, ""), new OutOfMemoryError()}) {
            replies.add(bad);
            try {
                feed.searchHistory();
                fail();
            } catch (FeedError e) {
                assertEquals(EmbedContract.ERROR_NETWORK, e.code);
            }
        }
        assertEquals(java.util.Arrays.asList("a"), feed.lastSearchHistory());
    }

    @Test
    public void theHostsLanguageIsAskedForFromThenOn() throws Exception {
        Feed f = feed();
        replies.add(history());
        f.setLanguage("fr-FR");
        f.suggestions("rock");
        assertTrue(urls.get(0), urls.get(0).endsWith("&hl=fr"));
    }

    @Test
    public void aListInAnotherLanguageIsNotReadFromTheCache() throws Exception {
        Feed f = feed();
        replies.add(new Feed.Response(200, home));
        replies.add(new Feed.Response(200, home));
        f.load(Feed.HOME, false);
        f.load(Feed.HOME, false);
        assertEquals(1, urls.size());
        f.setLanguage("en");
        f.load(Feed.HOME, false);
        assertEquals(2, urls.size());
    }

    @Test
    public void theLanguageIsTheTagsFirstPart() {
        assertEquals("vi", Feed.language("vi-VN"));
        assertEquals("vi", Feed.language("vi"));
        assertEquals("zh", Feed.language("zh-Hant-TW"));
        assertEquals("id", Feed.language("id-ID"));
        assertEquals("en", Feed.language("und"));
        assertEquals("en", Feed.language(""));
        assertEquals("en", Feed.language(null));
    }
}
