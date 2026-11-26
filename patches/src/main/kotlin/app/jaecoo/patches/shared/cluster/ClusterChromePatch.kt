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
 * Hides the views named in [hiddenIds] while the app's window is on a display other than the
 * main one (the instrument cluster). The call goes at the top of [applicationClass].onCreate.
 * Runtime side: extensions/cluster, see docs/design.md.
 */
fun clusterChromePatch(
    name: String,
    compatibility: Compatibility,
    applicationClass: String,
    hiddenIds: List<String>,
    /** True when the class has no onCreate of its own: hook the end of its constructor instead. */
    atConstructorEnd: Boolean = false,
): Patch {
    require(hiddenIds.isNotEmpty()) { "$name: hiddenIds must not be empty" }
    val invalid = hiddenIds.filterNot { VALID_RESOURCE_ENTRY.matches(it) }
    require(invalid.isEmpty()) { "$name: invalid Android resource entry names: $invalid" }

    return patch(
        name = name,
        description = "Hide parts of the screen that need touch while the app is shown on the instrument cluster.",
        default = true,
    ) {
        compatibleWith(compatibility)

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
                constructor.addInstructions(last, hookSmali(hiddenIds))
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
                    hookSmali(hiddenIds),
                )
            }
        }
    }
}

private fun hookSmali(hiddenIds: List<String>) = """
    invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->install(Landroid/app/Application;)V
    const-string p0, "${hiddenIds.joinToString(",")}"
    invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setIds(Ljava/lang/String;)V
"""
