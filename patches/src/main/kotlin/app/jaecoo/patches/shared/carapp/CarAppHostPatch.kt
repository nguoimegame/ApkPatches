package app.jaecoo.patches.shared.carapp

import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private val logger = Logger.getLogger("ApkPatches.CarAppHost")

/** Not renamed by R8 in Waze 5.24.5.0 nor VIETMAP LIVE 3.4.4. */
internal const val CAR_APP_BINDER_CLASS = "Landroidx/car/app/CarAppBinder;"
private const val GATE = "Lapp/jaecoo/extension/cluster/ProjectionGate;->allowedHost(Ljava/lang/Object;)Z"

/** Where the handshake asks the HostValidator about the host: `invoke {validator, hostInfo}` + `move-result`. */
internal data class HostValidatorCall(
    /** Index of the `move-result` after the validator call. */
    val moveResultIndex: Int,
    val hostInfoRegister: Int,
    val resultRegister: Int,
)

/**
 * Finds `HostValidator.isValidHost(HostInfo)Z` in one method of CarAppBinder. R8 may rename both
 * classes (VIETMAP: `validation/a;->b(Landroidx/car/app/I;)Z`), so HostInfo is the class whose
 * `<init>(String, int)` the same method calls, and the validator call is the boolean call that
 * takes only that class.
 */
internal fun findHostValidatorCall(instructions: List<Instruction>): HostValidatorCall? {
    val hostInfoTypes = instructions.mapNotNull { insn ->
        if (insn.opcode != Opcode.INVOKE_DIRECT && insn.opcode != Opcode.INVOKE_DIRECT_RANGE) return@mapNotNull null
        val ref = (insn as ReferenceInstruction).reference as? MethodReference ?: return@mapNotNull null
        val params = ref.parameterTypes.map { it.toString() }
        if (ref.name == "<init>" && params == listOf("Ljava/lang/String;", "I")) ref.definingClass else null
    }.toSet()
    if (hostInfoTypes.isEmpty()) return null

    for (i in 0 until instructions.size - 1) {
        val call = instructions[i]
        if (call.opcode != Opcode.INVOKE_VIRTUAL && call.opcode != Opcode.INVOKE_INTERFACE &&
            call.opcode != Opcode.INVOKE_VIRTUAL_RANGE && call.opcode != Opcode.INVOKE_INTERFACE_RANGE
        ) continue
        val ref = (call as ReferenceInstruction).reference as? MethodReference ?: continue
        if (ref.returnType != "Z") continue
        val params = ref.parameterTypes.map { it.toString() }
        if (params.size != 1 || params[0] !in hostInfoTypes) continue
        val move = instructions[i + 1]
        if (move.opcode != Opcode.MOVE_RESULT) continue
        val hostInfoRegister = when (call) {
            is FiveRegisterInstruction -> call.registerD
            is RegisterRangeInstruction -> call.startRegister + 1
            else -> continue
        }
        return HostValidatorCall(i + 1, hostInfoRegister, (move as OneRegisterInstruction).registerA)
    }
    return null
}

/**
 * Lets JaecooApp act as the Android Auto template host of an app built on the Car App Library
 * (`androidx.car.app.CarAppService`): when the app's HostValidator refuses the host during the
 * handshake, `ProjectionGate.allowedHost(hostInfo)` (extensions/cluster) gets a second say and
 * accepts `com.example.jaecooapp`. Every other host is still judged by the app alone.
 * Google Maps uses the older Gearhead projection instead (`Google Maps projection caller`).
 */
fun carAppHostPatch(name: String, compatibility: Compatibility): Patch = patch(
    name = name,
    description = "Let JaecooApp host the app's Android Auto (Car App Library) screen to show the map in a card.",
    default = true,
) {
    compatibleWith(compatibility)

    extendWith("extensions/cluster.mpe")

    execute {
        val binder = mutableClassDefBy(CAR_APP_BINDER_CLASS)
        var hooked = 0
        for (method in binder.methods) {
            val instructions = method.implementation?.instructions?.toList() ?: continue
            val call = findHostValidatorCall(instructions) ?: continue
            val after = call.moveResultIndex + 1
            if (after >= instructions.size) {
                throw PatchException("${method.name}: nothing after the host validator call")
            }
            method.addInstructionsWithLabels(
                after,
                """
                    if-nez v${call.resultRegister}, :host_ok
                    invoke-static/range { v${call.hostInfoRegister} .. v${call.hostInfoRegister} }, $GATE
                    move-result v${call.resultRegister}
                """.trimIndent(),
                ExternalLabel("host_ok", method.getInstruction(after)),
            )
            hooked++
            logger.info("Hooked ProjectionGate.allowedHost in $CAR_APP_BINDER_CLASS->${method.name}")
        }
        if (hooked == 0) {
            throw PatchException("No HostValidator call found in $CAR_APP_BINDER_CLASS")
        }
    }
}
