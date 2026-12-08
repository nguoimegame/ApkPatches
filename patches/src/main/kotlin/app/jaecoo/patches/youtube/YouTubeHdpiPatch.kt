package app.jaecoo.patches.youtube

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Element

private const val DENSITY_PROVIDER = "app.jaecoo.extension.youtube.DensityProvider"

/**
 * Shows YouTube's own screens at hdpi (240 dpi) or more, so icons and text are larger on a car
 * screen; never lowers a higher density. The embedded JLauncher card keeps the display's density.
 */
@Suppress("unused")
val youTubeHdpiPatch = patch(
    name = "YouTube hdpi",
    description = "Show YouTube at hdpi (240 dpi) or more so icons and text are larger on car screens.",
    default = false,
) {
    compatibleWith(COMPATIBILITY_YOUTUBE_PREBUILT)

    extendWith("extensions/youtube.mpe")

    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val application = root.getElementsByTagName("application").item(0) as? Element
                ?: throw PatchException("No <application> in the decoded manifest")
            val packageName = root.getAttribute("package")
            application.appendChild(
                manifest.createElement("provider").apply {
                    setAttribute("android:name", DENSITY_PROVIDER)
                    setAttribute("android:authorities", "$packageName.jaecoo.density")
                    setAttribute("android:exported", "false")
                    setAttribute("android:initOrder", "1000")
                },
            )
        }
    }
}
