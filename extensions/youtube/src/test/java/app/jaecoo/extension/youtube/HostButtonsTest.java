package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import org.junit.Test;

public class HostButtonsTest {

    @Test
    public void keepsKnownIdsOnceInTheHostsOrder() {
        assertEquals(Arrays.asList("expand", "close"),
            HostButtons.clean(Arrays.asList("expand", "pip", null, "close", "expand")));
    }

    @Test
    public void anEmptyListShowsNoButtons() {
        assertEquals(0, HostButtons.clean(Arrays.<String>asList()).size());
    }

    @Test
    public void searchGoesOverListsOnly() {
        assertEquals(Arrays.asList("search", "collapse"),
            HostButtons.clean(Arrays.asList("search", "collapse")));
        assertEquals(Arrays.asList("collapse"), HostButtons.forPlayer(Arrays.asList("search", "collapse")));
    }

    @Test
    public void aHostWithoutAListGetsTheV4CardButtons() {
        assertEquals(Arrays.asList("split", "expand"), HostButtons.legacyCard(false));
        assertEquals(Arrays.asList("split", "collapse"), HostButtons.legacyCard(true));
        assertEquals(Arrays.asList("split", "collapse", "close"), HostButtons.LEGACY_PANEL);
    }
}
