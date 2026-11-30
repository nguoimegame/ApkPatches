package app.jaecoo.extension.cluster;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DensityOverrideTest {
    @Test
    public void wrapNullReturnsNull() {
        assertNull(DensityOverride.wrap(null));
    }

    @Test
    public void scaledDpComputesHdpiDimensions() {
        // 1280x1606 head unit at 240 dpi -> 853x1070 dp (1.5x larger UI than 160 dpi)
        assertEquals(853, DensityOverride.scaledDp(1280, 240));
        assertEquals(1070, DensityOverride.scaledDp(1606, 240));
        // Tiny positive pixel count clamps to at least 1 dp
        assertEquals(1, DensityOverride.scaledDp(1, 240));
        // Non-positive inputs return 0 (unset)
        assertEquals(0, DensityOverride.scaledDp(0, 240));
        assertEquals(0, DensityOverride.scaledDp(-10, 240));
        assertEquals(0, DensityOverride.scaledDp(1280, 0));
    }
}
