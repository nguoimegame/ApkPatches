package app.jaecoo.extension.chatgpt;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** The availability answer ChatGPT's Play services code gets instead of Google's certificate check. */
public class MicroGTest {

    @Test
    public void installedAndEnabledIsSuccess() {
        assertEquals(0, MicroG.status(true, true));
    }

    @Test
    public void missingIsServiceMissing() {
        assertEquals(1, MicroG.status(false, false));
        assertEquals(1, MicroG.status(false, true));
    }

    @Test
    public void disabledIsServiceDisabled() {
        assertEquals(3, MicroG.status(true, false));
    }

    @Test
    public void nullContextNeverThrows() {
        assertEquals(1, MicroG.availability(null));
    }

    @Test
    public void packageIsMicrogRe() {
        assertEquals("app.revanced.android.gms", MicroG.PACKAGE);
    }
}
