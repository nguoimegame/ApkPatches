package android.os;

import java.lang.reflect.Field;

/**
 * Test double for the Jaecoo head unit: getSystemService(Vibrator) returns a real Vibrator whose
 * vibrator service binder is null, so its calls throw NullPointerException. Lives in android.os to
 * reach the package-private constructor; created without running it (the android.jar stub
 * constructor throws). The final methods of the stub throw RuntimeException("Stub!"), which stands
 * in for the NPE of the real SystemVibrator.
 */
public final class BrokenVibrator extends Vibrator {

    public static Vibrator create() throws Exception {
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field f = unsafeClass.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        Object unsafe = f.get(null);
        return (Vibrator) unsafeClass.getMethod("allocateInstance", Class.class)
                .invoke(unsafe, BrokenVibrator.class);
    }

    private BrokenVibrator() {
    }

    @Override
    public void cancel() {
        throw new NullPointerException("IVibratorService is null");
    }

    @Override
    public boolean hasAmplitudeControl() {
        throw new NullPointerException("IVibratorService is null");
    }

    @Override
    public boolean hasVibrator() {
        throw new NullPointerException("IVibratorService is null");
    }
}
