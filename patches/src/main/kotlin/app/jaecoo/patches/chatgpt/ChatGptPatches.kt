package app.jaecoo.patches.chatgpt

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction3rc
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction35c
import com.android.tools.smali.dexlib2.iface.instruction.formats.Instruction3rc
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import java.util.logging.Logger

private val logger = Logger.getLogger("ApkPatches.ChatGPT")

/** A Vibrator call to rewrite, or null. Throws (via safeVibratorTarget) for an unwrapped one. */
private fun vibratorTarget(instruction: com.android.tools.smali.dexlib2.iface.instruction.Instruction): MethodReference? {
    if (instruction.opcode != Opcode.INVOKE_VIRTUAL && instruction.opcode != Opcode.INVOKE_VIRTUAL_RANGE) return null
    val ref = (instruction as ReferenceInstruction).reference as? MethodReference ?: return null
    return safeVibratorTarget(ref)
}

private fun ClassDef.callsVibrator(): Boolean =
    !isExtensionClass(type) && methods.any { m ->
        m.implementation?.instructions?.any { vibratorTarget(it) != null } == true
    }

/**
 * The head unit has no vibrator, so getSystemService(Vibrator) is null and ChatGPT crashed
 * calling it. Every invoke-virtual on android.os.Vibrator becomes an invoke-static on
 * SafeVibrator with the same registers (the Vibrator is the first one). See docs/chatgpt.md.
 */
@Suppress("unused")
val chatGptNoVibratorPatch = patch(
    name = "ChatGPT no vibrator",
    description = "Do not crash on head units without a vibrator.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_CHATGPT)

    extendWith("extensions/chatgpt.mpe")

    execute {
        val callers = mutableListOf<ClassDef>()
        classDefForEach { if (it.callsVibrator()) callers += it }

        var rewritten = 0
        for (classDef in callers) {
            for (method in mutableClassDefBy(classDef).methods) {
                val instructions = method.implementation?.instructions ?: continue
                for (index in instructions.indices) {
                    val instruction = instructions[index]
                    val target = vibratorTarget(instruction) ?: continue
                    val replacement = if (instruction is Instruction35c) {
                        BuilderInstruction35c(
                            Opcode.INVOKE_STATIC,
                            instruction.registerCount,
                            instruction.registerC,
                            instruction.registerD,
                            instruction.registerE,
                            instruction.registerF,
                            instruction.registerG,
                            target,
                        )
                    } else {
                        instruction as Instruction3rc
                        BuilderInstruction3rc(
                            Opcode.INVOKE_STATIC_RANGE,
                            instruction.startRegister,
                            instruction.registerCount,
                            target,
                        )
                    }
                    method.replaceInstruction(index, replacement)
                    rewritten++
                }
            }
        }
        if (rewritten == 0) {
            throw PatchException("No Vibrator call found; ChatGPT changed how it vibrates, see docs/chatgpt.md")
        }
        logger.info("Rewrote $rewritten Vibrator calls in ${callers.size} classes")
    }
}

/** ChatGPT asks for Android 12 (API 32); the J7 runs Android 11. */
@Suppress("unused")
val chatGptMinSdkPatch = patch(
    name = "ChatGPT min SDK 30",
    description = "Let ChatGPT install on Android 11.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_CHATGPT)

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val usesSdk = manifest.documentElement.getElementsByTagName("uses-sdk").item(0)
                as? org.w3c.dom.Element
                ?: throw PatchException("No uses-sdk in the decoded manifest")
            usesSdk.setAttribute("android:minSdkVersion", "30")
        }
    }
}
