package app.jaecoo.patches.tiktok

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

/**
 * TikTok Lite from tiktok.com/miniapk. One version only: the extension reaches the feed by obfuscated class names
 * (TikTokNames.java), which change with every release. auto-patch-tiktok.yml writes the names of each new release
 * before it builds, and only then patches with --force.
 */
internal val COMPATIBILITY_TIKTOK_LITE = Compatibility(
    name = "TikTok Lite",
    packageName = "com.zhiliaoapp.musically.go",
    apkFileType = ApkFileType.APK,
    appIconColor = 0xFE2C55,
    targets = listOf(AppTarget(version = "40.4.25")),
)

private const val SERVICE = "app.jaecoo.extension.tiktok.TikTokEmbedService"
private const val START_PROVIDER = "app.jaecoo.extension.tiktok.StartProvider"

/** JaecooApp's own floor: no head unit is older. */
private const val MIN_SDK = "29"

/**
 * Adds TikTokEmbedService so JaecooApp can show TikTok's "For You" videos inside a JLauncher card and panel, through
 * SurfaceControlViewHost. Contract: ../JaecooApp/docs/tiktok-embed-contract.md. StartProvider gives TikTok's own screen
 * the audio focus it never asks for: without it the Jaecoo J7 keeps it silent. Also appends our build number to
 * versionName ([TIKTOK_REVISION]) so jstore sees each new patched build as an update.
 */
@Suppress("unused")
val tikTokEmbedPlayerPatch = patch(
    name = "TikTok embed player",
    description = "Let JaecooApp show TikTok videos inside a JLauncher card.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_TIKTOK_LITE)

    extendWith("extensions/tiktok.mpe")

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            root.setAttribute(
                "android:versionName",
                tikTokVersionName(root.getAttribute("android:versionName"), TIKTOK_REVISION),
            )
            // Below 24 Android wants a v1 signature too, which the patcher does not write.
            val usesSdk = root.getElementsByTagName("uses-sdk").item(0) as? Element
                ?: throw PatchException("No <uses-sdk> in the decoded manifest")
            usesSdk.setAttribute("android:minSdkVersion", MIN_SDK)
            val application = root.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("No <application> in the decoded manifest")
            application.appendChild(
                manifest.createElement("service").apply {
                    setAttribute("android:name", SERVICE)
                    setAttribute("android:exported", "true")
                },
            )
            application.appendChild(
                manifest.createElement("provider").apply {
                    setAttribute("android:name", START_PROVIDER)
                    setAttribute("android:authorities", "${root.getAttribute("package")}.jaecoo.start")
                    setAttribute("android:exported", "false")
                },
            )
        }
    }
}
