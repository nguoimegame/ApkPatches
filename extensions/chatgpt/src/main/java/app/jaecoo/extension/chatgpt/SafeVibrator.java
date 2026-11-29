package app.jaecoo.extension.chatgpt;

import android.annotation.SuppressLint;
import android.media.AudioAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.util.Log;

/**
 * Crash-safe stand-ins for the methods of {@link Vibrator}. The patch turns every
 * {@code invoke-virtual Landroid/os/Vibrator;->X(...)} in ChatGPT into
 * {@code invoke-static SafeVibrator->X(Vibrator, ...)}, same registers, so this class must keep
 * exactly the name, parameters and return type of each original, with the Vibrator first.
 *
 * The Jaecoo head unit has no vibrator. Depending on the firmware, getSystemService(Vibrator) is
 * null, or (Jaecoo J7, Android 11) a SystemVibrator whose vibrator service binder is null, whose
 * query methods such as areAllPrimitivesSupported then throw NullPointerException. Either way a
 * wrapper does nothing or answers "not supported"; it never lets an error from the Vibrator through
 * and never returns null.
 *
 * Lint suppressions: the host APK (ChatGPT, minSdk >= 30) owns {@code VIBRATE} permission,
 * API-level guards for API 31+ methods, and the constant arrays passed through from its own code.
 * See docs/chatgpt.md.
 */
@SuppressLint({"MissingPermission", "NewApi", "WrongConstant"})
public final class SafeVibrator {

    /** Vibrator.VIBRATION_EFFECT_SUPPORT_NO (API 30), written out so it does not depend on the stub. */
    static final int EFFECT_SUPPORT_NO = 2;

    private static final String TAG = "ApkPatches";

    private static boolean logged;

    private SafeVibrator() {
    }

    /** Logs the first failure only: ChatGPT calls these often and the cause is always the same. */
    private static void failed(String method, Throwable t) {
        if (logged) {
            return;
        }
        logged = true;
        try {
            Log.w(TAG, "SafeVibrator." + method + " failed, treating as no vibrator", t);
        } catch (Throwable ignored) {
            // Logging must never be the reason we crash (e.g. JVM unit tests on stub android.jar).
        }
    }

    public static void vibrate(Vibrator v, long milliseconds) {
        if (v == null) {
            return;
        }
        try {
            v.vibrate(milliseconds);
        } catch (RuntimeException e) {
            failed("vibrate", e);
        }
    }

    public static void vibrate(Vibrator v, long milliseconds, AudioAttributes attributes) {
        if (v == null) {
            return;
        }
        try {
            v.vibrate(milliseconds, attributes);
        } catch (RuntimeException e) {
            failed("vibrate", e);
        }
    }

    public static void vibrate(Vibrator v, long[] pattern, int repeat) {
        if (v == null) {
            return;
        }
        try {
            v.vibrate(pattern, repeat);
        } catch (RuntimeException e) {
            failed("vibrate", e);
        }
    }

    public static void vibrate(Vibrator v, long[] pattern, int repeat, AudioAttributes attributes) {
        if (v == null) {
            return;
        }
        try {
            v.vibrate(pattern, repeat, attributes);
        } catch (RuntimeException e) {
            failed("vibrate", e);
        }
    }

    public static void vibrate(Vibrator v, VibrationEffect effect) {
        if (v == null) {
            return;
        }
        try {
            v.vibrate(effect);
        } catch (RuntimeException e) {
            failed("vibrate", e);
        }
    }

    public static void vibrate(Vibrator v, VibrationEffect effect, AudioAttributes attributes) {
        if (v == null) {
            return;
        }
        try {
            v.vibrate(effect, attributes);
        } catch (RuntimeException e) {
            failed("vibrate", e);
        }
    }

    public static void cancel(Vibrator v) {
        if (v == null) {
            return;
        }
        try {
            v.cancel();
        } catch (RuntimeException e) {
            failed("cancel", e);
        }
    }

    public static boolean hasVibrator(Vibrator v) {
        if (v == null) {
            return false;
        }
        try {
            return v.hasVibrator();
        } catch (RuntimeException e) {
            failed("hasVibrator", e);
            return false;
        }
    }

    public static boolean hasAmplitudeControl(Vibrator v) {
        if (v == null) {
            return false;
        }
        try {
            return v.hasAmplitudeControl();
        } catch (RuntimeException e) {
            failed("hasAmplitudeControl", e);
            return false;
        }
    }

    /** API 30. */
    public static boolean areAllPrimitivesSupported(Vibrator v, int[] primitiveIds) {
        if (v == null) {
            return false;
        }
        try {
            return v.areAllPrimitivesSupported(primitiveIds);
        } catch (RuntimeException e) {
            failed("areAllPrimitivesSupported", e);
            return false;
        }
    }

    /** API 30. */
    public static boolean[] arePrimitivesSupported(Vibrator v, int[] primitiveIds) {
        if (v != null) {
            try {
                boolean[] result = v.arePrimitivesSupported(primitiveIds);
                if (result != null) {
                    return result;
                }
            } catch (RuntimeException e) {
                failed("arePrimitivesSupported", e);
            }
        }
        return new boolean[primitiveIds == null ? 0 : primitiveIds.length];
    }

    /** API 30. */
    public static int areAllEffectsSupported(Vibrator v, int[] effectIds) {
        if (v == null) {
            return EFFECT_SUPPORT_NO;
        }
        try {
            return v.areAllEffectsSupported(effectIds);
        } catch (RuntimeException e) {
            failed("areAllEffectsSupported", e);
            return EFFECT_SUPPORT_NO;
        }
    }

    /** API 30. */
    public static int[] areEffectsSupported(Vibrator v, int[] effectIds) {
        if (v != null) {
            try {
                int[] result = v.areEffectsSupported(effectIds);
                if (result != null) {
                    return result;
                }
            } catch (RuntimeException e) {
                failed("areEffectsSupported", e);
            }
        }
        int[] none = new int[effectIds == null ? 0 : effectIds.length];
        java.util.Arrays.fill(none, EFFECT_SUPPORT_NO);
        return none;
    }

    /** API 31. */
    public static int[] getPrimitiveDurations(Vibrator v, int[] primitiveIds) {
        if (v != null) {
            try {
                int[] result = v.getPrimitiveDurations(primitiveIds);
                if (result != null) {
                    return result;
                }
            } catch (RuntimeException e) {
                failed("getPrimitiveDurations", e);
            }
        }
        return new int[primitiveIds == null ? 0 : primitiveIds.length];
    }
}
