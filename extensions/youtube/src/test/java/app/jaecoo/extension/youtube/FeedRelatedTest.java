package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class FeedRelatedTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static final String PLAYING = "PLAYINGNOW1";

    private final List<String> urls = new ArrayList<>();
    private final List<JSONObject> bodies = new ArrayList<>();
    private final List<Map<String, String>> headers = new ArrayList<>();
    private Feed.Response reply;
    private Feed feed;

    @Before
    public void setUp() throws Exception {
        InputStream in = getClass().getClassLoader().getResourceAsStream("related.json");
        reply = new Feed.Response(200, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        Feed.TokenSource noToken = new Feed.TokenSource() {
            @Override
            public String token() {
                throw new AssertionError("suggestions need no account");
            }

            @Override
            public void invalidate(String token) {
                throw new AssertionError("suggestions need no account");
            }
        };
        Feed.Transport transport = (url, body, sent) -> {
            urls.add(url);
            try {
                bodies.add(new JSONObject(new String(body, StandardCharsets.UTF_8)));
            } catch (org.json.JSONException e) {
                throw new AssertionError(e);
            }
            headers.add(sent);
            return reply;
        };
        feed = new Feed(tmp.newFolder("cache"), "21.35.448", "vi", noToken, transport, () -> 1L);
    }

    @Test
    public void keepsRecordedVideosButNotThePlayingOne() throws Exception {
        FeedPage page = feed.related(PLAYING, false);
        assertEquals(2, page.videos.size());
        assertEquals("RRRRRRRRRR1", page.videos.get(0).videoId);
        assertEquals("Related one", page.videos.get(0).title);
        assertEquals("Channel R", page.videos.get(0).channel);
        assertEquals("RRRRRRRRRR2", page.videos.get(1).videoId);
        // The only continuation of the reply is the comments'.
        assertNull(page.continuation);
    }

    @Test
    public void asksTheMobileWebClientWithoutTheAccount() throws Exception {
        feed.related(PLAYING, false);
        assertTrue(urls.get(0).startsWith("https://youtubei.googleapis.com/youtubei/v1/next?"));
        assertEquals(PLAYING, bodies.get(0).getString("videoId"));
        JSONObject client = bodies.get(0).getJSONObject("context").getJSONObject("client");
        assertEquals("MWEB", client.getString("clientName"));
        assertEquals("vi", client.getString("hl"));
        assertFalse("the network says the country", client.has("gl"));
        assertFalse(headers.get(0).containsKey("Authorization"));
    }

    @Test
    public void theLastAnswerIsKeptUntilForced() throws Exception {
        assertNull(feed.cachedRelated(PLAYING));
        FeedPage page = feed.related(PLAYING, false);
        assertEquals(page, feed.related(PLAYING, false));
        assertEquals(page, feed.cachedRelated(PLAYING));
        assertNull(feed.cachedRelated("RRRRRRRRRR1"));
        assertEquals(1, urls.size());
        feed.related(PLAYING, true);
        assertEquals(2, urls.size());
        feed.related("RRRRRRRRRR1", false);
        assertEquals(3, urls.size());
    }

    @Test
    public void aRefusalIsANetworkErrorAndNotASignIn() {
        reply = new Feed.Response(403, "");
        try {
            feed.related(PLAYING, false);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NETWORK, e.code);
        }
        assertNull(feed.cachedRelated(PLAYING));
    }

    @Test
    public void brokenJsonIsANetworkError() {
        reply = new Feed.Response(200, "<html>");
        try {
            feed.related(PLAYING, false);
            fail();
        } catch (FeedError e) {
            assertEquals(EmbedContract.ERROR_NETWORK, e.code);
        }
    }
}
