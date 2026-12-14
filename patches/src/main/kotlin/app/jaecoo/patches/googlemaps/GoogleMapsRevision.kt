package app.jaecoo.patches.googlemaps

import app.jaecoo.patches.shared.loadRevision
import app.jaecoo.patches.shared.revisedVersionName
import org.w3c.dom.Document

/**
 * Our build number on top of the Google Maps version. Raise it by one whenever a rebuild of the same Maps version
 * must reach installed devices (new patch bundle or patches): jstore only offers a different versionName.
 */
private const val GOOGLE_MAPS_REVISION_RESOURCE = "app/jaecoo/patches/googlemaps/revision.txt"

internal val GOOGLE_MAPS_REVISION: Int by lazy { loadRevision(GOOGLE_MAPS_REVISION_RESOURCE) }

internal fun appendGoogleMapsRevision(manifest: Document, revision: Int) {
    val root = manifest.documentElement
    root.setAttribute("android:versionName", revisedVersionName(root.getAttribute("android:versionName"), revision))
}
