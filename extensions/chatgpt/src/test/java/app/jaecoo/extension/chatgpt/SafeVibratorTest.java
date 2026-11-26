package app.jaecoo.extension.chatgpt;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import org.junit.Test;

/**
 * The head unit has no vibrator, so getSystemService(Vibrator) is null there. Every wrapper
 * must then do nothing or answer "not supported", never throw and never return null.
 */
public class SafeVibratorTest {

    @Test
    public void vibrateWithNullDoesNothing() {
        SafeVibrator.vibrate(null, 100L);
        SafeVibrator.vibrate(null, 100L, null);
        SafeVibrator.vibrate(null, new long[]{0, 50}, -1);
        SafeVibrator.vibrate(null, new long[]{0, 50}, -1, null);
        SafeVibrator.vibrate(null, (android.os.VibrationEffect) null);
        SafeVibrator.vibrate(null, (android.os.VibrationEffect) null, null);
        SafeVibrator.cancel(null);
    }

    @Test
    public void nullVibratorSupportsNothing() {
        assertFalse(SafeVibrator.hasVibrator(null));
        assertFalse(SafeVibrator.hasAmplitudeControl(null));
        assertFalse(SafeVibrator.areAllPrimitivesSupported(null, new int[]{1, 2}));
    }

    @Test
    public void arraysKeepLength() {
        assertArrayEquals(new boolean[]{false, false, false},
                SafeVibrator.arePrimitivesSupported(null, new int[]{1, 2, 3}));
        assertArrayEquals(new int[]{2, 2}, SafeVibrator.areEffectsSupported(null, new int[]{0, 1}));
        assertArrayEquals(new int[]{0}, SafeVibrator.getPrimitiveDurations(null, new int[]{1}));
        assertEquals(2, SafeVibrator.areAllEffectsSupported(null, new int[]{0}));
    }

    @Test
    public void nullArrayArgument() {
        assertFalse(SafeVibrator.areAllPrimitivesSupported(null, null));
        assertArrayEquals(new boolean[0], SafeVibrator.arePrimitivesSupported(null, null));
        assertArrayEquals(new int[0], SafeVibrator.areEffectsSupported(null, null));
        assertArrayEquals(new int[0], SafeVibrator.getPrimitiveDurations(null, null));
        assertEquals(2, SafeVibrator.areAllEffectsSupported(null, null));
    }
}
