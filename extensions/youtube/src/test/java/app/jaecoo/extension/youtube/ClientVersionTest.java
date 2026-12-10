package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ClientVersionTest {

    @Test
    public void dropsOurBuildNumber() {
        assertEquals("21.35.448", ClientVersion.of("21.35.448.2"));
        assertEquals("21.35.448", ClientVersion.of("21.35.448"));
    }

    @Test
    public void oddNamesFallBack() {
        assertEquals(ClientVersion.FALLBACK, ClientVersion.of(null));
        assertEquals(ClientVersion.FALLBACK, ClientVersion.of("beta"));
    }
}
