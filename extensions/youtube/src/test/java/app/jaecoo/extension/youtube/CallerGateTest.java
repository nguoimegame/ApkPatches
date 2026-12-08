package app.jaecoo.extension.youtube;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CallerGateTest {

    @Test
    public void jaecooAppIsAllowed() {
        assertTrue(CallerGate.isAllowed(new String[] {"com.example.jaecooapp"}));
    }

    @Test
    public void sharedUidWithJaecooAppIsAllowed() {
        assertTrue(CallerGate.isAllowed(new String[] {"other.app", "com.example.jaecooapp"}));
    }

    @Test
    public void noPackagesAreRefused() {
        assertFalse(CallerGate.isAllowed(null));
        assertFalse(CallerGate.isAllowed(new String[] {}));
    }

    @Test
    public void lookalikePackageIsRefused() {
        assertFalse(CallerGate.isAllowed(new String[] {"com.example.jaecooapp.evil"}));
    }
}
