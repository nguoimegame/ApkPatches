package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class DensityTest {

    @Test
    public void lowDensityGoesUpToHdpi() {
        assertEquals(240, Density.target(160));
    }

    @Test
    public void hdpiStays() {
        assertEquals(240, Density.target(240));
    }

    @Test
    public void higherDensityIsNeverLowered() {
        assertEquals(320, Density.target(320));
    }
}
