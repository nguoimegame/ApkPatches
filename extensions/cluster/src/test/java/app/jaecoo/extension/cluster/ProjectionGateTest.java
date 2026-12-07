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

    @Test
    public void allowsJaecooAppAsCarAppHost() {
        assertTrue(ProjectionGate.isAllowedHost("com.example.jaecooapp", new String[] {"com.example.jaecooapp"}));
    }

    @Test
    public void refusesCarAppHostThatClaimsAnotherUidsPackage() {
        assertFalse(ProjectionGate.isAllowedHost("com.example.jaecooapp", new String[] {"com.evil"}));
        assertFalse(ProjectionGate.isAllowedHost("com.evil", new String[] {"com.evil"}));
        assertFalse(ProjectionGate.isAllowedHost("com.example.jaecooapp", null));
        assertFalse(ProjectionGate.isAllowedHost(null, new String[] {"com.example.jaecooapp"}));
    }
}
