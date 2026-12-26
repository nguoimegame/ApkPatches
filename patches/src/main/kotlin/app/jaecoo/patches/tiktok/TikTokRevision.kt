package app.jaecoo.patches.tiktok

import app.jaecoo.patches.shared.loadRevision
import app.jaecoo.patches.shared.revisedVersionName

/**
 * Our build number on top of TikTok Lite's version, in the resource file below. Raise it by one whenever the TikTok
 * extension or patch changes: the patched APK's versionName becomes `40.4.25.<revision>`, so jstore offers the update.
 */
internal const val TIKTOK_REVISION_RESOURCE = "app/jaecoo/patches/tiktok/revision.txt"

internal val TIKTOK_REVISION: Int by lazy { loadRevision(TIKTOK_REVISION_RESOURCE) }

internal fun tikTokVersionName(upstream: String, revision: Int): String = revisedVersionName(upstream, revision)
