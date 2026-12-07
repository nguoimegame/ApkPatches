package app.jaecoo.patches.shared.carapp

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x
import com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CarAppHostPatchTest {

    private fun invoke(opcode: Opcode, ref: ImmutableMethodReference, vararg regs: Int): Instruction {
        val r = regs.toList() + List(5 - regs.size) { 0 }
        return ImmutableInstruction35c(opcode, regs.size, r[0], r[1], r[2], r[3], r[4], ref)
    }

    private fun moveResult(reg: Int) = ImmutableInstruction11x(Opcode.MOVE_RESULT, reg)

    private fun init(cls: String) =
        ImmutableMethodReference(cls, "<init>", listOf("Ljava/lang/String;", "I"), "V")

    @Test
    fun findsWazeIsValidHost() {
        // Waze 5.24.5.0 CarAppBinder.verifyHandshakeInfo (names kept).
        val hostInfo = "Landroidx/car/app/HostInfo;"
        val insns = listOf(
            invoke(Opcode.INVOKE_DIRECT, init(hostInfo), 0, 1, 4),
            invoke(
                Opcode.INVOKE_VIRTUAL,
                ImmutableMethodReference("Landroidx/car/app/validation/HostValidator;", "isValidHost", listOf(hostInfo), "Z"),
                2, 0,
            ),
            moveResult(2),
            ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0),
        )
        assertEquals(HostValidatorCall(moveResultIndex = 2, hostInfoRegister = 0, resultRegister = 2), findHostValidatorCall(insns))
    }

    @Test
    fun findsObfuscatedVietmapValidator() {
        // VIETMAP LIVE 3.4.4 CarAppBinder.onHandshakeCompleted (R8 renamed HostInfo to I).
        val hostInfo = "Landroidx/car/app/I;"
        val insns = listOf(
            invoke(Opcode.INVOKE_DIRECT, init(hostInfo), 5, 3, 4),
            invoke(Opcode.INVOKE_VIRTUAL, ImmutableMethodReference("Landroidx/car/app/t;", "g", listOf(hostInfo), "V"), 1, 5),
            invoke(
                Opcode.INVOKE_VIRTUAL,
                ImmutableMethodReference("Landroidx/car/app/validation/a;", "b", listOf(hostInfo), "Z"),
                6, 5,
            ),
            moveResult(6),
            ImmutableInstruction10x(Opcode.RETURN_VOID),
        )
        assertEquals(HostValidatorCall(moveResultIndex = 3, hostInfoRegister = 5, resultRegister = 6), findHostValidatorCall(insns))
    }

    @Test
    fun ignoresMethodsWithoutHostInfo() {
        val insns = listOf(
            invoke(
                Opcode.INVOKE_VIRTUAL,
                ImmutableMethodReference("La;", "b", listOf("Lc;"), "Z"),
                0, 1,
            ),
            moveResult(0),
        )
        assertNull(findHostValidatorCall(insns))
    }
}
