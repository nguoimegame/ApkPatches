package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.jaecoo.patches.shared.loadRevision
import app.jaecoo.patches.shared.revisedVersionName
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.resourcePatch
import org.w3c.dom.Document

/** Raise by one whenever the Waze patches change: it is also in the release tag and file name (tools/upstream.py). */
private const val WAZE_REVISION_RESOURCE = "app/jaecoo/patches/waze/revision.txt"

/** WazeMod's own version, e.g. `V17.3 Build b1867be` or `V18 Build 2be5156 Android`. */
private const val WAZE_MOD_VERSION_ASSET = "assets/wz_mod_version.txt"

private val MOD_VERSION = Regex("""^[vV]?(\d+)(?:\.(\d+))?(?=\s|$)""")

internal val WAZE_REVISION: Int by lazy { loadRevision(WAZE_REVISION_RESOURCE) }

/** `V18 Build …` = `18.0`, `V17.3 Build …` = `17.3`: always two parts, so jstore compares them in order. */
internal fun wazeModVersion(text: String): String {
    val match = MOD_VERSION.find(text.trim())
        ?: throw PatchException("Unexpected WazeMod version '${text.trim()}' in $WAZE_MOD_VERSION_ASSET")
    return "${match.groupValues[1]}.${match.groupValues[2].ifEmpty { "0" }}"
}

internal fun appendWazeVersion(manifest: Document, modVersion: String, revision: Int) {
    val root = manifest.documentElement
    val upstream = root.getAttribute("android:versionName")
    root.setAttribute("android:versionName", revisedVersionName(upstream, revision, modVersion))
}

/**
 * Several WazeMod releases share one Waze versionName (V17.2 to V18 are all 5.27.90.900), so jstore never offered
 * them as updates. Waze itself reports a version compiled into its code, not this one. See docs/waze.md.
 */
@Suppress("unused")
val wazeVersionPatch = resourcePatch(
    name = "Waze version name",
    description = "Add the WazeMod version and our build number to versionName so jstore offers the update.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        val asset = get(WAZE_MOD_VERSION_ASSET)
        if (!asset.exists()) throw PatchException("$WAZE_MOD_VERSION_ASSET is missing")
        val modVersion = wazeModVersion(asset.readText())
        document("AndroidManifest.xml").use { appendWazeVersion(it, modVersion, WAZE_REVISION) }
    }
}
