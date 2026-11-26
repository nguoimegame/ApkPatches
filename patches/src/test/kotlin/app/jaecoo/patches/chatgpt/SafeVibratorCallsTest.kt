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

class RewriteTest {
    private val vibrateLong = ImmutableMethodReference("Landroid/os/Vibrator;", "vibrate", listOf("J"), "V")

    @Test
    fun invokeVirtualKeepsItsRegisters() {
        // invoke-virtual {v1, v2, v3}, Vibrator->vibrate(J)V  (v1 = vibrator, v2:v3 = long)
        val call = com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
            com.android.tools.smali.dexlib2.Opcode.INVOKE_VIRTUAL, 3, 1, 2, 3, 0, 0, vibrateLong,
        )
        val out = rewriteVibratorCall(call) as com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
        assertEquals(com.android.tools.smali.dexlib2.Opcode.INVOKE_STATIC, out.opcode)
        assertEquals(listOf(3, 1, 2, 3), listOf(out.registerCount, out.registerC, out.registerD, out.registerE))
        assertEquals("Lapp/jaecoo/extension/chatgpt/SafeVibrator;", (out.reference as com.android.tools.smali.dexlib2.iface.reference.MethodReference).definingClass)
    }

    @Test
    fun invokeVirtualRangeKeepsStartAndCount() {
        val call = com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction3rc(
            com.android.tools.smali.dexlib2.Opcode.INVOKE_VIRTUAL_RANGE, 17, 3, vibrateLong,
        )
        val out = rewriteVibratorCall(call) as com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
        assertEquals(com.android.tools.smali.dexlib2.Opcode.INVOKE_STATIC_RANGE, out.opcode)
        assertEquals(17, out.startRegister)
        assertEquals(3, out.registerCount)
        assertEquals("vibrate", (out.reference as com.android.tools.smali.dexlib2.iface.reference.MethodReference).name)
    }

    @Test
    fun otherCallsAreLeftAlone() {
        val other = ImmutableMethodReference("Landroid/os/VibratorManager;", "getDefaultVibrator", emptyList(), "Landroid/os/Vibrator;")
        val call = com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
            com.android.tools.smali.dexlib2.Opcode.INVOKE_VIRTUAL, 1, 4, 0, 0, 0, 0, other,
        )
        assertNull(rewriteVibratorCall(call))
    }
}
