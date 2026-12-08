package app.jaecoo.patches.youtube

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

/** Prebuilt YouTube from vanced.to (already patched, package renamed for microG). SPIKE. */
private val COMPATIBILITY_YOUTUBE_PREBUILT = Compatibility(
    name = "YouTube (prebuilt)",
    packageName = "app.morphe.android.youtube",
    apkFileType = ApkFileType.APK,
    appIconColor = 0xFF0000,
    targets = listOf(AppTarget(version = "21.35.448")),
)

private const val SERVICE = "app.jaecoo.extension.youtube.EmbedPlayerService"

/**
 * SPIKE (throwaway): adds EmbedPlayerService so JaecooApp can show a video player inside a
 * JLauncher card through SurfaceControlViewHost. See ../JaecooApp/docs/youtube-jlauncher-research.md.
 */
@Suppress("unused")
val youTubeEmbedPlayerPatch = patch(
    name = "YouTube embed player",
    description = "Let JaecooApp show a YouTube video inside a launcher card (spike).",
    default = false,
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_PREBUILT)

    extendWith("extensions/youtube.mpe")

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val application = manifest.documentElement.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("No <application> in the decoded manifest")
            application.appendChild(
                manifest.createElement("service").apply {
                    setAttribute("android:name", SERVICE)
                    setAttribute("android:exported", "true")
                },
            )
        }
    }
}
