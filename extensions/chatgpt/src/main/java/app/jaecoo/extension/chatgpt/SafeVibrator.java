package app.jaecoo.extension.chatgpt;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;

/**
 * Null-safe stand-ins for the methods of {@link Vibrator}. The patch turns every
 * {@code invoke-virtual Landroid/os/Vibrator;->X(...)} in ChatGPT into
 * {@code invoke-static SafeVibrator->X(Vibrator, ...)}, same registers, so this class must keep
 * exactly the name, parameters and return type of each original, with the Vibrator first.
 *
 * The Jaecoo head unit has no vibrator: getSystemService(Vibrator) returns null there and ChatGPT
 * crashed calling these on null. With a null Vibrator a wrapper does nothing or answers "not
 * supported"; otherwise it calls the real method and lets its result or error through.
 *
 * Lint suppressions: the host APK (ChatGPT, minSdk >= 30) owns {@code VIBRATE} permission,
 * API-level guards for API 31+ methods, and the constant arrays passed through from its own code.
 * See docs/chatgpt.md.
 */
@SuppressLint({"MissingPermission", "NewApi", "WrongConstant"})
public final class SafeVibrator {

    /** Vibrator.VIBRATION_EFFECT_SUPPORT_NO (API 30), written out so it does not depend on the stub. */
    static final int EFFECT_SUPPORT_NO = 2;

    private SafeVibrator() {
    }

    public static void vibrate(Vibrator v, long milliseconds) {
        if (v != null) {
            v.vibrate(milliseconds);
        }
    }

    public static void vibrate(Vibrator v, long milliseconds, AudioAttributes attributes) {
        if (v != null) {
            v.vibrate(milliseconds, attributes);
        }
    }

    public static void vibrate(Vibrator v, long[] pattern, int repeat) {
        if (v != null) {
            v.vibrate(pattern, repeat);
        }
    }

    public static void vibrate(Vibrator v, long[] pattern, int repeat, AudioAttributes attributes) {
        if (v != null) {
            v.vibrate(pattern, repeat, attributes);
        }
    }

    public static void vibrate(Vibrator v, VibrationEffect effect) {
        if (v != null) {
            v.vibrate(effect);
        }
    }

    public static void vibrate(Vibrator v, VibrationEffect effect, AudioAttributes attributes) {
        if (v != null) {
            v.vibrate(effect, attributes);
        }
    }

    public static void cancel(Vibrator v) {
        if (v != null) {
            v.cancel();
        }
    }

    public static boolean hasVibrator(Vibrator v) {
        return v != null && v.hasVibrator();
    }

    public static boolean hasAmplitudeControl(Vibrator v) {
        return v != null && v.hasAmplitudeControl();
    }

    /** API 30. */
    public static boolean areAllPrimitivesSupported(Vibrator v, int[] primitiveIds) {
        return v != null && v.areAllPrimitivesSupported(primitiveIds);
    }

    /** API 30. */
    public static boolean[] arePrimitivesSupported(Vibrator v, int[] primitiveIds) {
        if (v != null) {
            return v.arePrimitivesSupported(primitiveIds);
        }
        return new boolean[primitiveIds == null ? 0 : primitiveIds.length];
    }

    /** API 30. */
    public static int areAllEffectsSupported(Vibrator v, int[] effectIds) {
        return v != null ? v.areAllEffectsSupported(effectIds) : EFFECT_SUPPORT_NO;
    }

    /** API 30. */
    public static int[] areEffectsSupported(Vibrator v, int[] effectIds) {
        if (v != null) {
            return v.areEffectsSupported(effectIds);
        }
        int[] none = new int[effectIds == null ? 0 : effectIds.length];
        java.util.Arrays.fill(none, EFFECT_SUPPORT_NO);
        return none;
    }

    /** API 31. */
    public static int[] getPrimitiveDurations(Vibrator v, int[] primitiveIds) {
        if (v != null) {
            return v.getPrimitiveDurations(primitiveIds);
        }
        return new int[primitiveIds == null ? 0 : primitiveIds.length];
    }
}
