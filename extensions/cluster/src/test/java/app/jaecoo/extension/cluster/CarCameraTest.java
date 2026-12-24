package app.jaecoo.extension.cluster;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

public class CarCameraTest {

    private final Map<String, Boolean> stored = new HashMap<>();
    private int applied;

    /** SharedPreferences over {@link #stored}, with only the calls CarCamera makes. */
    private SharedPreferences prefs() {
        Map<String, Boolean> pending = new HashMap<>();
        ClassLoader loader = getClass().getClassLoader();
        Object editor = Proxy.newProxyInstance(loader, new Class<?>[] {SharedPreferences.Editor.class}, (self, method, args) -> {
            if (method.getName().equals("putBoolean")) {
                pending.put((String) args[0], (Boolean) args[1]);
                return self;
            }
            assertEquals("apply", method.getName());
            stored.putAll(pending);
            applied++;
            return null;
        });
        return (SharedPreferences) Proxy.newProxyInstance(loader, new Class<?>[] {SharedPreferences.class}, (self, method, args) -> {
            if (method.getName().equals("edit")) {
                return editor;
            }
            assertEquals("getBoolean", method.getName());
            return stored.getOrDefault((String) args[0], (Boolean) args[1]);
        });
    }

    @Test
    public void turnsNorthUpOff() {
        stored.put("north_up_preferred", true);
        stored.put("compass_overview_preferred", false);
        stored.put("traffic", true);
        assertTrue(CarCamera.clearFlat(prefs()));
        assertFalse(stored.get("north_up_preferred"));
        assertTrue(stored.get("traffic"));
    }

    @Test
    public void turnsRouteOverviewOff() {
        stored.put("north_up_preferred", true);
        stored.put("compass_overview_preferred", true);
        assertTrue(CarCamera.clearFlat(prefs()));
        assertFalse(stored.get("north_up_preferred"));
        assertFalse(stored.get("compass_overview_preferred"));
    }

    @Test
    public void writesNothingWhenAlready3d() {
        stored.put("north_up_preferred", false);
        assertFalse(CarCamera.clearFlat(prefs()));
        assertEquals(0, applied);
        assertEquals(1, stored.size());
    }
}
