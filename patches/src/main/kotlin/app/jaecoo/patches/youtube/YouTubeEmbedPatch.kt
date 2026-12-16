package app.jaecoo.patches.youtube

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

/** Prebuilt YouTube from vanced.to (already patched by Morphe, package renamed for microG). */
internal val COMPATIBILITY_YOUTUBE_PREBUILT = Compatibility(
    name = "YouTube (prebuilt)",
    packageName = "app.morphe.android.youtube",
    apkFileType = ApkFileType.APK,
    appIconColor = 0xFF0000,
    targets = listOf(AppTarget(version = "21.35.448")),
)

private const val SERVICE = "app.jaecoo.extension.youtube.YouTubeEmbedService"
private const val ACCOUNT_PICK = "app.jaecoo.extension.youtube.AccountPickActivity"

/**
 * Adds YouTubeEmbedService so JaecooApp can show the signed-in home and subscriptions lists and play
 * a video inside a JLauncher card and panel, through SurfaceControlViewHost, and AccountPickActivity
 * for the card's "sign in". Contract: ../JaecooApp/docs/youtube-embed-contract.md. Also appends our build number to
 * versionName ([YOUTUBE_REVISION]) so jstore sees each new patched build as an update.
 */
@Suppress("unused")
val youTubeEmbedPlayerPatch = patch(
    name = "YouTube embed player",
    description = "Let JaecooApp show YouTube lists and play videos inside a JLauncher card.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_PREBUILT)

    dependsOn(youTubeNoticePatch)

    extendWith("extensions/youtube.mpe")

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            root.setAttribute(
                "android:versionName",
                youTubeVersionName(root.getAttribute("android:versionName"), YOUTUBE_REVISION),
            )
            val application = root.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("No <application> in the decoded manifest")
            application.appendChild(
                manifest.createElement("service").apply {
                    setAttribute("android:name", SERVICE)
                    setAttribute("android:exported", "true")
                },
            )
            application.appendChild(
                manifest.createElement("activity").apply {
                    setAttribute("android:name", ACCOUNT_PICK)
                    setAttribute("android:exported", "true")
                    setAttribute("android:excludeFromRecents", "true")
                    setAttribute("android:theme", "@android:style/Theme.Translucent.NoTitleBar")
                },
            )
        }
    }
}
