package app.jaecoo.patches.chatgpt

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_CHATGPT
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import java.util.logging.Logger

private val logger = Logger.getLogger("ApkPatches.ChatGPT")

internal const val MICROG_EXTENSION_CLASS = "Lapp/jaecoo/extension/chatgpt/MicroG;"

/** The action Credential Manager's Sign in with Google binds to; the patch fails if it is gone. */
internal const val IDENTITY_SIGN_IN_ACTION = "com.google.android.gms.auth.api.identity.service.signin.START"

/** The smali that replaces a `const-string` of a GMS name with its microG RE spelling, or null. */
internal fun microgConstString(instruction: Instruction, names: Set<String> = MICROG_NAMES): String? {
    val opcode = instruction.opcode
    if (opcode != Opcode.CONST_STRING && opcode != Opcode.CONST_STRING_JUMBO) return null
    val value = ((instruction as ReferenceInstruction).reference as StringReference).string
    val replacement = microgString(value, names) ?: return null
    val register = (instruction as OneRegisterInstruction).registerA
    val mnemonic = if (opcode == Opcode.CONST_STRING_JUMBO) "const-string/jumbo" else "const-string"
    return "$mnemonic v$register, \"$replacement\""
}

private fun ClassDef.mentionsGms(): Boolean =
    !isExtensionClass(type) && methods.any { m ->
        m.implementation?.instructions?.any { microgConstString(it) != null } == true
    }

/**
 * Lets ChatGPT sign in with Google through microG RE (`app.revanced.android.gms`) on a head unit
 * without Google Play services. See docs/chatgpt.md.
 *
 * - Every GMS action / permission / authority string and the GMS package name in ChatGPT's code
 *   use microG RE's spelling, so Play services clients bind to microG RE.
 * - The Play services availability check answers from [MICROG_EXTENSION_CLASS]: it would otherwise
 *   reject microG RE for not carrying Google's certificate (SERVICE_INVALID).
 * - The manifest lists microG RE in `<queries>`, moves FCM's c2dm names to microG RE and tells
 *   microG RE ChatGPT's Play certificate, which Google checks before issuing a sign-in token.
 */
@Suppress("unused")
val chatGptMicrogPatch = patch(
    name = "ChatGPT microG support",
    description = "Sign in with Google through microG RE instead of Google Play services.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_CHATGPT)

    extendWith("extensions/chatgpt.mpe")

    execute {
        document("AndroidManifest.xml").use { manifest ->
            patchChatGptManifestForMicrog(manifest)
        }

        val callers = mutableListOf<ClassDef>()
        classDefForEach { if (it.mentionsGms()) callers += it }

        var rewritten = 0
        var signInRewritten = false
        for (classDef in callers) {
            for (method in mutableClassDefBy(classDef).methods) {
                val instructions = method.implementation?.instructions ?: continue
                for (index in instructions.indices) {
                    val instruction = instructions[index]
                    val smali = microgConstString(instruction) ?: continue
                    val value = ((instruction as ReferenceInstruction).reference as StringReference).string
                    if (value == IDENTITY_SIGN_IN_ACTION) signInRewritten = true
                    method.replaceInstruction(index, smali)
                    rewritten++
                }
            }
        }
        if (!signInRewritten) {
            throw PatchException("No $IDENTITY_SIGN_IN_ACTION in ChatGPT; its Google sign-in changed, see docs/chatgpt.md")
        }
        logger.info("Pointed $rewritten GMS strings in ${callers.size} classes at $MICROG_PACKAGE")

        // GooglePlayServicesUtilLight / GoogleApiAvailabilityLight.isGooglePlayServicesAvailable(Context, int).
        val availability = Fingerprint(
            returnType = "I",
            parameters = listOf("Landroid/content/Context;", "I"),
            strings = listOf("MetadataValueReader", "This should never happen."),
        ).method
        val isStatic = AccessFlags.STATIC.isSet(availability.accessFlags)
        val context = if (isStatic) "p0" else "p1"
        val result = if (isStatic) "p1" else "p2"
        availability.addInstructions(
            0,
            """
                invoke-static/range { $context .. $context }, $MICROG_EXTENSION_CLASS->availability(Landroid/content/Context;)I
                move-result $result
                return $result
            """.trimIndent(),
        )
        logger.info("Availability check ${availability.definingClass}->${availability.name} answers from MicroG")
    }
}
