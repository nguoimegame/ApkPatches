package app.jaecoo.patches.chatgpt

import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SafeVibratorCallsTest {

    private fun ref(cls: String, name: String, params: List<String>, ret: String) =
        ImmutableMethodReference(cls, name, params, ret)

    @Test
    fun vibrateEffectMapsToStatic() {
        val target = safeVibratorTarget(
            ref("Landroid/os/Vibrator;", "vibrate", listOf("Landroid/os/VibrationEffect;"), "V"),
        )!!
        assertEquals("Lapp/jaecoo/extension/chatgpt/SafeVibrator;", target.definingClass)
        assertEquals("vibrate", target.name)
        assertEquals(listOf("Landroid/os/Vibrator;", "Landroid/os/VibrationEffect;"), target.parameterTypes.map { it.toString() })
        assertEquals("V", target.returnType)
    }

    @Test
    fun arrayReturnKept() {
        val target = safeVibratorTarget(
            ref("Landroid/os/Vibrator;", "areAllPrimitivesSupported", listOf("[I"), "Z"),
        )!!
        assertEquals(listOf("Landroid/os/Vibrator;", "[I"), target.parameterTypes.map { it.toString() })
        assertEquals("Z", target.returnType)
    }

    @Test
    fun otherClassIgnored() {
        assertNull(
            safeVibratorTarget(
                ref("Landroid/os/VibratorManager;", "getDefaultVibrator", emptyList(), "Landroid/os/Vibrator;"),
            ),
        )
    }

    @Test
    fun unknownMethodFails() {
        val e = assertFailsWith<PatchException> {
            safeVibratorTarget(ref("Landroid/os/Vibrator;", "getId", emptyList(), "I"))
        }
        assertTrue(e.message!!.contains("getId"))
    }
}

class ExtensionClassTest {
    @Test
    fun safeVibratorAndItsD8OutlinesAreSkipped() {
        // D8 moves API 26+ calls of SafeVibrator into synthetic outline classes. Rewriting the
        // Vibrator call inside one would make SafeVibrator call itself forever.
        assertTrue(isExtensionClass("Lapp/jaecoo/extension/chatgpt/SafeVibrator;"))
        assertTrue(isExtensionClass("Lapp/jaecoo/extension/chatgpt/SafeVibrator\$\$ExternalSyntheticApiModelOutline0;"))
    }

    @Test
    fun appClassesAreRewritten() {
        assertEquals(false, isExtensionClass("Lst81;"))
        assertEquals(false, isExtensionClass("Lcom/openai/chatgpt/MainActivity;"))
    }
}
