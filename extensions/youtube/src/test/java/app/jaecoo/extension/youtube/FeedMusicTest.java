package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.json.JSONObject;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class FeedMusicTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<String> urls = new ArrayList<>();
    private final List<JSONObject> bodies = new ArrayList<>();
    private final List<Map<String, String>> headers = new ArrayList<>();
    private Feed.Response page;
    /** null: no network. */
    private Feed.Response chart;
    private long now = 1L;
    private Feed feed;

    @Before
    public void setUp() throws Exception {
        page = new Feed.Response(200, resource("music.json"));
        chart = new Feed.Response(200, resource("music_chart.json"));
        Feed.TokenSource noToken = new Feed.TokenSource() {
            @Override
            public String token() {
                throw new AssertionError("music needs no account");
            }

            @Override
            public void invalidate(String token) {
                throw new AssertionError("music needs no account");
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
            Feed.Response answer = url.contains("/v1/browse?") ? page : chart;
            if (answer == null) {
                throw new IOException("offline");
            }
            return answer;
        };
        feed = new Feed(tmp.newFolder("cache"), "21.35.448", "vi", noToken, transport, () -> now);
    }

    private String resource(String name) throws IOException {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String> ids(FeedPage page) {
        List<String> out = new ArrayList<>();
        for (FeedVideo v : page.videos) {
            out.add(v.videoId);
        }
        return out;
    }

    @Test
    public void newVideosThenTheChartWithoutRepeats() throws Exception {
        FeedPage music = feed.load(Feed.MUSIC, false);
        assertEquals(Arrays.asList("NNNNNNNNNN1", "NNNNNNNNNN2", "CCCCCCCCCC1", "CCCCCCCCCC2"), ids(music));
        assertEquals("Chart one", music.videos.get(2).title);
        assertEquals("Artist C", music.videos.get(2).channel);
        assertEquals("4:56", music.videos.get(2).length);
        assertNull(music.continuation);
    }

    @Test
    public void asksTheMobileWebClientWithoutTheAccount() throws Exception {
        feed.load(Feed.MUSIC, false);
        assertEquals(2, urls.size());
        assertTrue(bodies.get(0).getString("browseId").startsWith("UC"));
        assertTrue(urls.get(1).contains("/v1/next?"));
        assertEquals("PLtop100videos", bodies.get(1).getString("playlistId"));
        for (int i = 0; i < 2; i++) {
            JSONObject client = bodies.get(i).getJSONObject("context").getJSONObject("client");
            assertEquals("MWEB", client.getString("clientName"));
            assertFalse("the network says the country", client.has("gl"));
            assertFalse(headers.get(i).containsKey("Authorization"));
        }
    }

    @Test
    public void withoutTheChartTheNewVideosStillShow() throws Exception {
        chart = null;
        assertEquals(Arrays.asList("NNNNNNNNNN1", "NNNNNNNNNN2"), ids(feed.load(Feed.MUSIC, false)));
        // Half a list is not kept: the next opening asks for the chart again.
        assertNull(feed.cached(Feed.MUSIC));
    }

    @Test
    public void aCountryWithoutAChartHasTheNewVideos() throws Exception {
        page = new Feed.Response(200, resource("music.json").replace("compactPlaylistRenderer", "otherRenderer"));
        assertEquals(Arrays.asList("NNNNNNNNNN1", "NNNNNNNNNN2"), ids(feed.load(Feed.MUSIC, false)));
        assertEquals(1, urls.size());
    }

    @Test
    public void isKeptLikeTheOtherLists() throws Exception {
        FeedPage music = feed.load(Feed.MUSIC, false);
        assertEquals(ids(music), ids(feed.load(Feed.MUSIC, false)));
        assertEquals(ids(music), ids(feed.cached(Feed.MUSIC)));
        assertEquals(2, urls.size());
        now += Feed.CACHE_MS;
        feed.load(Feed.MUSIC, false);
        assertEquals(4, urls.size());
    }

    @Test
    public void aFailureIsANetworkError() throws Exception {
        for (Feed.Response bad : new Feed.Response[] {null, new Feed.Response(403, "{}"), new Feed.Response(200, "<html>")}) {
            page = bad;
            try {
                feed.load(Feed.MUSIC, true);
                fail();
            } catch (FeedError e) {
                assertEquals(EmbedContract.ERROR_NETWORK, e.code);
            }
        }
    }
}
