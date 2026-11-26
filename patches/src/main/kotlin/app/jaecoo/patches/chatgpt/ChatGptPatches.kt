package app.jaecoo.patches.chatgpt

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.iface.ClassDef
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.util.logging.Logger

private val logger = Logger.getLogger("ApkPatches.ChatGPT")

private fun ClassDef.callsVibrator(): Boolean =
    !isExtensionClass(type) && methods.any { m ->
        m.implementation?.instructions?.any { rewriteVibratorCall(it) != null } == true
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
                    val replacement = rewriteVibratorCall(instructions[index]) ?: continue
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

/** Lowers `uses-sdk@android:minSdkVersion` to at most [maxMinSdk], preserving already-lower values. */
internal fun clampMinSdk(manifest: Document, maxMinSdk: Int) {
    val usesSdk = manifest.documentElement.getElementsByTagName("uses-sdk").item(0)
        as? Element
        ?: throw PatchException("No uses-sdk in the decoded manifest")
    val current = usesSdk.getAttribute("android:minSdkVersion").toIntOrNull()
    if (current == null || current > maxMinSdk) {
        usesSdk.setAttribute("android:minSdkVersion", maxMinSdk.toString())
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
            clampMinSdk(manifest, 30)
        }
    }
}
