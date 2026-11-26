package app.jaecoo.patches.chatgpt

import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference

internal const val VIBRATOR_CLASS = "Landroid/os/Vibrator;"
internal const val SAFE_VIBRATOR_CLASS = "Lapp/jaecoo/extension/chatgpt/SafeVibrator;"

/**
 * Methods of android.os.Vibrator that SafeVibrator (extensions/chatgpt) wraps, as name plus
 * parameter descriptors. Keep in step with SafeVibrator.java.
 */
private val WRAPPED = setOf(
    "vibrate(J)",
    "vibrate(JLandroid/media/AudioAttributes;)",
    "vibrate([JI)",
    "vibrate([JILandroid/media/AudioAttributes;)",
    "vibrate(Landroid/os/VibrationEffect;)",
    "vibrate(Landroid/os/VibrationEffect;Landroid/media/AudioAttributes;)",
    "cancel()",
    "hasVibrator()",
    "hasAmplitudeControl()",
    "areAllPrimitivesSupported([I)",
    "arePrimitivesSupported([I)",
    "areAllEffectsSupported([I)",
    "areEffectsSupported([I)",
    "getPrimitiveDurations([I)",
)

private const val EXTENSION_PACKAGE = "Lapp/jaecoo/extension/"

/**
 * True for classes of our own extensions: SafeVibrator and the outline classes D8 makes for it
 * (`SafeVibrator$$ExternalSyntheticApiModelOutlineN`). Their Vibrator calls are the real ones
 * and must stay, or SafeVibrator would call itself forever.
 */
fun isExtensionClass(type: String): Boolean = type.startsWith(EXTENSION_PACKAGE)

/**
 * The static SafeVibrator method that replaces a call to [ref], or null when [ref] is not a
 * Vibrator method. Fails for a Vibrator method that has no wrapper yet, so a new ChatGPT build
 * that calls one is noticed instead of crashing on the car.
 */
fun safeVibratorTarget(ref: MethodReference): MethodReference? {
    if (ref.definingClass != VIBRATOR_CLASS) return null
    val key = ref.name + ref.parameterTypes.joinToString("", "(", ")")
    if (key !in WRAPPED) {
        throw PatchException("No SafeVibrator wrapper for $key")
    }
    return ImmutableMethodReference(
        SAFE_VIBRATOR_CLASS,
        ref.name,
        listOf(VIBRATOR_CLASS) + ref.parameterTypes.map { it.toString() },
        ref.returnType,
    )
}
