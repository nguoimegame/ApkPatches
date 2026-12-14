package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PlaybackFailureTest {

    private static final String NO_CLIENT = "No client answered with streams";

    @Test
    public void tellsNoNetworkFromARefusal() {
        assertEquals(PlaybackFailure.FETCH_NO_DNS, PlaybackFailure.ofFetch(NO_CLIENT, false));
        assertEquals(PlaybackFailure.FETCH_REFUSED, PlaybackFailure.ofFetch(NO_CLIENT, true));
    }

    @Test
    public void aLiveStreamIsLiveWhateverTheNetwork() {
        String live = "No video and audio streams with an index";
        assertEquals(PlaybackFailure.FETCH_LIVE, PlaybackFailure.ofFetch(live, true));
        assertEquals(PlaybackFailure.FETCH_LIVE, PlaybackFailure.ofFetch(live, false));
    }

    @Test
    public void anUnknownFetchErrorIsOther() {
        assertEquals(PlaybackFailure.FETCH_OTHER, PlaybackFailure.ofFetch(null, true));
        assertEquals(PlaybackFailure.FETCH_OTHER, PlaybackFailure.ofFetch("something new", true));
    }

    @Test
    public void keepsTheHttpStatusOrThePlayerCode() {
        assertEquals(31403, PlaybackFailure.ofPlayer(2004, 403));
        assertEquals(36001, PlaybackFailure.ofPlayer(4001, 0));
    }

    @Test
    public void contractCodesAreNotDetails() {
        for (int code = 1; code <= 4; code++) {
            assertFalse(PlaybackFailure.isDetail(code));
        }
        assertTrue(PlaybackFailure.isDetail(PlaybackFailure.FETCH_NO_DNS));
    }
}
