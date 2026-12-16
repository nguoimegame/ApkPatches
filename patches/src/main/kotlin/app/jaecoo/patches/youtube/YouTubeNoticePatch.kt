package app.jaecoo.patches.youtube

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.util.returnEarly

private const val NOTICES = "Lapp/morphe/extension/shared/patches/"

/**
 * Startup dialogs that the upstream patches baked into the prebuilt APK: the "experimental app version" warning
 * (the APK is newer than their recommended version) and the "new patches available" prompt. Neither can be acted
 * on from a car, and the first one blocks the app until confirmed.
 */
private val NOTICE_METHODS = listOf(
    "ExperimentalAppNoticePatch" to "showExperimentalNoticeIfNeeded",
    "PatchesUpdateNoticePatch" to "showNoticeIfNeeded",
)

internal val youTubeNoticePatch = bytecodePatch {
    execute {
        NOTICE_METHODS.forEach { (className, methodName) ->
            Fingerprint(
                definingClass = "$NOTICES$className;",
                name = methodName,
                returnType = "V",
                parameters = listOf("Landroid/app/Activity;"),
            ).method.returnEarly()
        }
    }
}
