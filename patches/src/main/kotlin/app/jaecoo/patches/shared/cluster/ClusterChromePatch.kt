package app.jaecoo.patches.shared.cluster

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.Patch
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.cloneParameters
import app.morphe.patcher.util.numberOfParameterRegistersLogical

private const val EXTENSION_CLASS = "Lapp/jaecoo/extension/cluster/ClusterChrome;"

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
): Patch = patch(
    name = name,
    description = "Hide parts of the screen that need touch while the app is shown on the instrument cluster.",
    default = true,
) {
    compatibleWith(compatibility)

    extendWith("extensions/cluster.mpe")

    execute {
        val onCreate = Fingerprint(
            definingClass = applicationClass,
            name = "onCreate",
            returnType = "V",
            parameters = listOf(),
        )
        // cloneParameters() copies `this` to its old register, which frees p0 for the string.
        // install() goes first because it needs the Application; the ids are only read later,
        // when the first Activity resumes.
        onCreate.method.cloneParameters().apply {
            addInstructions(
                numberOfParameterRegistersLogical,
                """
                    invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->install(Landroid/app/Application;)V
                    const-string p0, "${hiddenIds.joinToString(",")}"
                    invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setIds(Ljava/lang/String;)V
                """,
            )
        }
    }
}
