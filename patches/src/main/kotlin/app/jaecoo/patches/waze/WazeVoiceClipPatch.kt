package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val WAZE_I18N_CLASS = "Lcom/waze/gw/I18n;"

/** Log text WazeMod throws when it refuses its Vietnamese clips; marks the voice-queue worker. */
internal const val WAZE_CLIP_GATE_STRING = "built-in clips are Vietnamese, voice is "

private fun Instruction.callsI18n(name: String): Boolean {
    if (opcode != Opcode.INVOKE_STATIC && opcode != Opcode.INVOKE_STATIC_RANGE) return false
    val ref = (this as? ReferenceInstruction)?.reference as? MethodReference ?: return false
    return ref.definingClass == WAZE_I18N_CLASS && ref.name == name && ref.parameterTypes.isEmpty() &&
        ref.returnType == "Ljava/lang/String;"
}

/**
 * Index of the `move-result-object` after the single `I18n.voiceTag()` call, or a [PatchException]
 * when WazeMod changed the voice-queue worker (zero or several calls, or no result register).
 */
internal fun voiceTagResultIndex(instructions: List<Instruction>): Int {
    val calls = instructions.indices.filter { instructions[it].callsI18n("voiceTag") }
    if (calls.size != 1) {
        throw PatchException("Expected one I18n.voiceTag() call in the voice-queue worker, found ${calls.size}")
    }
    val result = calls.single() + 1
    if (instructions.getOrNull(result)?.opcode != Opcode.MOVE_RESULT_OBJECT) {
        throw PatchException("I18n.voiceTag() result is not kept; WazeMod changed, see docs/waze.md")
    }
    return result
}

/**
 * WazeMod plays its built-in Vietnamese clips (`voice_waze/`, `voice_short/`) unless
 * `I18n.voiceTag()` names a language other than `vi`. Right after Waze starts the selected voice is
 * not known yet (`CONFIG_VALUE_VOICES_SELECTED_VOICE_ID` still empty), `voiceTag()` is null and the
 * first "current speed limit" line is Vietnamese even with an English voice. When the voice is
 * unknown this falls back to `I18n.uiTag()` (the Waze app language, remembered across launches).
 * See docs/waze.md.
 */
@Suppress("unused")
val wazeVoiceClipLanguagePatch = patch(
    name = "Waze voice clip language",
    description = "Do not play WazeMod's Vietnamese voice clips at startup when Waze is not in Vietnamese.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        val method = Fingerprint(
            returnType = "V",
            parameters = listOf(),
            filters = listOf(string(WAZE_CLIP_GATE_STRING)),
        ).method
        val instructions = method.implementation?.instructions?.toList()
            ?: throw PatchException("Voice-queue worker has no code")
        val result = voiceTagResultIndex(instructions)
        val register = (instructions[result] as OneRegisterInstruction).registerA
        // The label must name the existing next instruction: a label at the end of the snippet
        // resolves to its offset inside the snippet, not inside the method.
        method.addInstructionsWithLabels(
            result + 1,
            """
                if-nez v$register, :jaecoo_voice_known
                invoke-static {}, $WAZE_I18N_CLASS->uiTag()Ljava/lang/String;
                move-result-object v$register
            """.trimIndent(),
            ExternalLabel("jaecoo_voice_known", method.getInstruction(result + 1)),
        )
    }
}
