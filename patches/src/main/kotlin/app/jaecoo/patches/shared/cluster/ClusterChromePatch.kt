package app.jaecoo.patches.shared.cluster

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.cloneParameters
import app.morphe.patcher.util.numberOfParameterRegistersLogical
import com.android.tools.smali.dexlib2.Opcode

private const val EXTENSION_CLASS = "Lapp/jaecoo/extension/cluster/ClusterChrome;"
private val VALID_RESOURCE_ENTRY = Regex("^[A-Za-z0-9_]+$")

/**
 * Hides the views named in [hiddenIds] and [hiddenTags] while the app's window is on a display
 * other than the main one (the instrument cluster). The call goes at the top of
 * [applicationClass].onCreate. Runtime side: extensions/cluster, see docs/design.md.
 */
fun clusterChromePatch(
    name: String,
    compatibility: Compatibility,
    applicationClass: String,
    hiddenIds: List<String>,
    /** Optional string View tags (View.getTag()) to hide for views added in code without XML ids. */
    hiddenTags: List<String> = emptyList(),
    /** Optional helper patches to run alongside this cluster chrome patch. */
    dependsOnPatches: List<Patch> = emptyList(),
    /** True when the class has no onCreate of its own: hook the end of its constructor instead. */
    atConstructorEnd: Boolean = false,
): Patch {
    require(hiddenIds.isNotEmpty() || hiddenTags.isNotEmpty()) {
        "$name: hiddenIds or hiddenTags must not be empty"
    }
    val invalidIds = hiddenIds.filterNot { VALID_RESOURCE_ENTRY.matches(it) }
    require(invalidIds.isEmpty()) { "$name: invalid Android resource entry names: $invalidIds" }
    val invalidTags = hiddenTags.filterNot { VALID_RESOURCE_ENTRY.matches(it) }
    require(invalidTags.isEmpty()) { "$name: invalid view tag names: $invalidTags" }

    return patch(
        name = name,
        description = "Hide parts of the screen that need touch while the app is shown on the instrument cluster.",
        default = true,
    ) {
        compatibleWith(compatibility)

        if (dependsOnPatches.isNotEmpty()) {
            dependsOn(*dependsOnPatches.toTypedArray())
        }

        extendWith("extensions/cluster.mpe")

        execute {
            if (atConstructorEnd) {
                val constructor = Fingerprint(
                    definingClass = applicationClass,
                    name = "<init>",
                    returnType = "V",
                    parameters = listOf(),
                ).method
                val instructions = constructor.implementation?.instructions
                    ?: throw PatchException("$applicationClass.<init> has no implementation")
                val last = instructions.size - 1
                if (instructions.count { it.opcode == Opcode.RETURN_VOID } != 1 ||
                    instructions.last().opcode != Opcode.RETURN_VOID
                ) {
                    throw PatchException("$applicationClass.<init> must end with a single return-void")
                }
                // `this` is initialised by the super call; p0 is not read again after the last call.
                constructor.addInstructions(last, hookSmali(hiddenIds, hiddenTags))
                return@execute
            }
            val onCreate = Fingerprint(
                definingClass = applicationClass,
                name = "onCreate",
                returnType = "V",
                parameters = listOf(),
            )
            // cloneParameters() copies `this` to its old register, which frees p0 for the string.
            // install() goes first because it needs the Application; the ids are only read later,
            // when the first Activity starts or resumes.
            onCreate.method.cloneParameters().apply {
                addInstructions(
                    numberOfParameterRegistersLogical,
                    hookSmali(hiddenIds, hiddenTags),
                )
            }
        }
    }
}

private fun hookSmali(hiddenIds: List<String>, hiddenTags: List<String>): String {
    val lines = mutableListOf(
        "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->install(Landroid/app/Application;)V",
    )
    if (hiddenIds.isNotEmpty()) {
        lines += """const-string p0, "${hiddenIds.joinToString(",")}""""
        lines += "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setIds(Ljava/lang/String;)V"
    }
    if (hiddenTags.isNotEmpty()) {
        lines += """const-string p0, "${hiddenTags.joinToString(",")}""""
        lines += "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setTags(Ljava/lang/String;)V"
    }
    return lines.joinToString("\n")
}
