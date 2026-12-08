package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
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
        return new Feed(cacheDir, "21.35.448", "vi", "VN", tokens, transport, () -> now);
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
        Feed f = new Feed(cacheDir, "21.35.448", "vi", "VN", new Feed.TokenSource() {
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
}
