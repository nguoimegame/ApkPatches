package app.jaecoo.extension.cluster;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProjectionGateTest {

    @Test
    public void allowsJaecooApp() {
        assertTrue(ProjectionGate.isAllowed(new String[] {"com.example.jaecooapp"}));
    }

    @Test
    public void allowsWhenAnyPackageOfTheUidMatches() {
        assertTrue(ProjectionGate.isAllowed(new String[] {"a.b", "com.example.jaecooapp"}));
    }

    @Test
    public void refusesOtherApps() {
        assertFalse(ProjectionGate.isAllowed(new String[] {"com.example.jaecooapp.evil"}));
        assertFalse(ProjectionGate.isAllowed(new String[0]));
        assertFalse(ProjectionGate.isAllowed(null));
    }
}
