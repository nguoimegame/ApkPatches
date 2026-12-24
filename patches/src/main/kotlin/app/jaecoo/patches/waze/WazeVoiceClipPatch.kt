package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

internal const val WAZE_I18N_CLASS = "Lcom/waze/gw/I18n;"

/** Log text WazeMod throws when it refuses its Vietnamese clips; marks the voice-queue worker. */
internal const val WAZE_CLIP_GATE_STRING = "built-in clips are Vietnamese, voice is "

private const val EXTENSION_CLASS = "Lapp/jaecoo/extension/waze/WazeVoiceLanguage;"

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

/** Indexes of every `return-object` of `I18n.voiceTag()`, last first so edits keep the others valid. */
internal fun returnObjectIndexes(instructions: List<Instruction>): List<Int> {
    val found = instructions.indices.filter { instructions[it].opcode == Opcode.RETURN_OBJECT }
    if (found.isEmpty()) throw PatchException("I18n.voiceTag() returns nothing; WazeMod changed, see docs/waze.md")
    return found.reversed()
}

/**
 * WazeMod plays its built-in Vietnamese clips (`voice_waze/`, `voice_short/`) unless
 * `I18n.voiceTag()` names a language other than `vi`. Right after Waze starts its config is not
 * loaded, `voiceTag()` is null and the first "current speed limit" line was Vietnamese whatever
 * voice was selected. When the voice is not known yet, `WazeVoiceLanguage.clipVoiceTag` reads the
 * selected voice Waze saved in `waze_config.db`; a voice it cannot identify plays no Vietnamese clip.
 *
 * While the selected voice is not loaded, `voiceTag()` can also answer `vi` from Waze's old TTS/prompt
 * settings, so every answer goes through `WazeVoiceLanguage.voiceTag`, which checks a `vi` against the
 * selected voice. That covers the clips and WazeMod's spoken (TTS) sentences.
 * See docs/waze.md.
 */
@Suppress("unused")
val wazeVoiceClipLanguagePatch = patch(
    name = "Waze voice clip language",
    description = "Do not play WazeMod's Vietnamese voice clips at startup when the selected Waze voice is not Vietnamese.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    extendWith("extensions/waze.mpe")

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
        method.addInstructions(
            result + 1,
            """
                invoke-static/range { v$register .. v$register }, $EXTENSION_CLASS->clipVoiceTag(Ljava/lang/String;)Ljava/lang/String;
                move-result-object v$register
            """.trimIndent(),
        )

        val voiceTag = Fingerprint(
            definingClass = WAZE_I18N_CLASS,
            name = "voiceTag",
            returnType = "Ljava/lang/String;",
            parameters = listOf(),
        ).method
        val voiceTagCode = voiceTag.implementation?.instructions?.toList()
            ?: throw PatchException("I18n.voiceTag() has no code")
        for (index in returnObjectIndexes(voiceTagCode)) {
            val tag = (voiceTagCode[index] as OneRegisterInstruction).registerA
            // Replace the return itself: branches that jump to it must reach the call too.
            voiceTag.replaceInstruction(
                index,
                "invoke-static/range { v$tag .. v$tag }, $EXTENSION_CLASS->voiceTag(Ljava/lang/String;)Ljava/lang/String;",
            )
            voiceTag.addInstructions(
                index + 1,
                """
                    move-result-object v$tag
                    return-object v$tag
                """.trimIndent(),
            )
        }
    }
}
