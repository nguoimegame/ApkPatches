package app.jaecoo.patches.waze

import app.morphe.patcher.patch.PatchException
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction10x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class WazeVoiceClipPatchTest {

    private fun callI18n(name: String): Instruction = BuilderInstruction35c(
        Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
        ImmutableMethodReference(WAZE_I18N_CLASS, name, emptyList(), "Ljava/lang/String;"),
    )

    private fun moveResult(register: Int): Instruction = BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, register)

    private val nop: Instruction = BuilderInstruction10x(Opcode.NOP)

    @Test
    fun findsTheResultOfTheSingleVoiceTagCall() {
        val code = listOf(nop, callI18n("uiTag"), moveResult(2), callI18n("voiceTag"), moveResult(3), nop)
        assertEquals(4, voiceTagResultIndex(code))
    }

    @Test
    fun failsWhenWazeModNoLongerCallsVoiceTag() {
        assertFailsWith<PatchException> { voiceTagResultIndex(listOf(nop, callI18n("uiTag"), moveResult(3))) }
    }

    @Test
    fun failsOnSeveralCalls() {
        val code = listOf(callI18n("voiceTag"), moveResult(3), callI18n("voiceTag"), moveResult(4))
        assertFailsWith<PatchException> { voiceTagResultIndex(code) }
    }

    @Test
    fun failsWhenTheResultIsDropped() {
        assertFailsWith<PatchException> { voiceTagResultIndex(listOf(callI18n("voiceTag"), nop)) }
    }

    @Test
    fun findsEveryReturnLastFirst() {
        val ret: Instruction = BuilderInstruction11x(Opcode.RETURN_OBJECT, 0)
        assertEquals(listOf(3, 1), returnObjectIndexes(listOf(nop, ret, nop, ret)))
        assertFailsWith<PatchException> { returnObjectIndexes(listOf(nop)) }
    }
}
