package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefForEach
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

private const val DOWNLOAD =
    "Lapp/jaecoo/extension/waze/WazeVoiceDownload;->download(Landroid/net/Uri;Landroid/net/Uri;)Ljava/lang/Object;"

/**
 * Waze's suspending `download(from: Uri, to: Uri)` built on `DownloadManager.enqueue`
 * (`com.waze.utils.ai.a` in 5.27.90.900; R8 renames it, so it is found by shape).
 */
internal fun isDownloadManagerDownload(method: Method): Boolean {
    if (AccessFlags.STATIC.isSet(method.accessFlags) || method.returnType != "Ljava/lang/Object;") return false
    val parameters = method.parameterTypes.map { it.toString() }
    if (parameters.size != 3 || parameters[0] != "Landroid/net/Uri;" || parameters[1] != "Landroid/net/Uri;") return false
    return method.implementation?.instructions?.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == "Landroid/app/DownloadManager;" && ref.name == "enqueue"
    } == true
}

/**
 * Picking a voice in Waze downloads its pack with DownloadManager and saves the choice only afterwards.
 * Jaecoo head units have no `com.android.providers.downloads`, so the download failed silently and the
 * voice went back to the old one. See docs/waze.md.
 */
@Suppress("unused")
val wazeVoiceDownloadPatch = patch(
    name = "Waze voice download",
    description = "Download Waze voice packs directly on head units that have no Android download service.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    extendWith("extensions/waze.mpe")

    execute {
        val found = mutableListOf<Pair<String, Method>>()
        classDefForEach { classDef ->
            classDef.methods.filter(::isDownloadManagerDownload).forEach { found += classDef.type to it }
        }
        if (found.size != 1) {
            throw PatchException("Expected one DownloadManager download(Uri, Uri), found ${found.size}; see docs/waze.md")
        }
        val (type, target) = found.single()
        val method = mutableClassDefBy(type).methods.single {
            it.name == target.name && it.parameterTypes.map(CharSequence::toString) == target.parameterTypes.map(CharSequence::toString)
        }
        method.addInstructionsWithLabels(
            0,
            """
                invoke-static/range { p1 .. p2 }, $DOWNLOAD
                move-result-object v0
                if-eqz v0, :waze_download
                return-object v0
            """.trimIndent(),
            ExternalLabel("waze_download", method.getInstruction(0)),
        )
    }
}
