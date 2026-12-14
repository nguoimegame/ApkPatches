package app.jaecoo.patches.youtube

import app.jaecoo.patches.shared.loadRevision
import app.jaecoo.patches.shared.parseRevision
import app.jaecoo.patches.shared.revisedVersionName

/**
 * Our build number on top of the vanced.to YouTube version, in the resource file below. Raise it by one whenever the
 * YouTube extension or patches change: the patched APK's versionName becomes `<upstream>.<revision>` (21.35.448.2),
 * so jstore offers the new build as an update, and tools/upstream.py names the release `youtube-...-r<revision>`, so
 * the daily workflow rebuilds without force_rebuild.
 */
internal const val YOUTUBE_REVISION_RESOURCE = "app/jaecoo/patches/youtube/revision.txt"

internal val YOUTUBE_REVISION: Int by lazy { loadRevision(YOUTUBE_REVISION_RESOURCE) }

internal fun parseYouTubeRevision(text: String): Int = parseRevision(text, YOUTUBE_REVISION_RESOURCE)

internal fun youTubeVersionName(upstream: String, revision: Int): String = revisedVersionName(upstream, revision)
