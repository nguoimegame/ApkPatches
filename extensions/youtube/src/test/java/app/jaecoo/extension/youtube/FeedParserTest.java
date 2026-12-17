package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;
import org.junit.Test;

public class FeedParserTest {

    private static JSONObject load(String name) throws Exception {
        InputStream in = FeedParserTest.class.getClassLoader().getResourceAsStream(name);
        try {
            return new JSONObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    public void homeKeepsGridVideosAndSkipsMixes() throws Exception {
        FeedPage page = FeedParser.parse(load("home.json"));
        assertEquals(2, page.videos.size());
        FeedVideo first = page.videos.get(0);
        assertEquals("AAAAAAAAAA1", first.videoId);
        assertEquals("First video", first.title);
        assertEquals("Channel One", first.channel);
        assertEquals("5:03", first.length);
        assertEquals("2 days ago", first.published);
        assertEquals("Second video", page.videos.get(1).title);
        assertEquals("1:02:03", page.videos.get(1).length);
    }

    @Test
    public void thumbnailClosestTo320Wide() throws Exception {
        FeedPage page = FeedParser.parse(load("home.json"));
        assertEquals("https://i.ytimg.com/vi/AAAAAAAAAA2/mqdefault.jpg", page.videos.get(1).thumbUrl);
        assertEquals("https://i.ytimg.com/vi/AAAAAAAAAA1/hqdefault.jpg", page.videos.get(0).thumbUrl);
    }

    @Test
    public void nextContinuationNotReload() throws Exception {
        assertEquals("NEXT_HOME", FeedParser.parse(load("home.json")).continuation);
    }

    @Test
    public void subscriptionsJoinTitleRunsAndSkipVideosWithoutLength() throws Exception {
        FeedPage page = FeedParser.parse(load("subs.json"));
        assertEquals(1, page.videos.size());
        assertEquals("Sub video", page.videos.get(0).title);
        assertNull(page.continuation);
    }

    @Test
    public void continuationPagePrefersTheCommandToken() throws Exception {
        FeedPage page = FeedParser.parse(load("continuation.json"));
        assertEquals(1, page.videos.size());
        assertEquals("CCCCCCCCCC1", page.videos.get(0).videoId);
        assertEquals("CMD_TOKEN", page.continuation);
    }

    @Test
    public void emptyResponseGivesEmptyPage() throws Exception {
        FeedPage page = FeedParser.parse(new JSONObject("{}"));
        assertEquals(0, page.videos.size());
        assertNull(page.continuation);
    }

    @Test
    public void searchResultsReadHeadlineAndOwnerAndSkipLiveWithoutLength() throws Exception {
        FeedPage page = FeedParser.parse(load("search.json"));
        assertEquals(2, page.videos.size());
        assertEquals("Found one", page.videos.get(0).title);
        assertEquals("Chan A", page.videos.get(0).channel);
        assertEquals("3:45", page.videos.get(0).length);
        assertEquals("Found two", page.videos.get(1).title);
        assertEquals("Chan B", page.videos.get(1).channel);
        assertEquals("NEXT_SEARCH", page.continuation);
    }
}
