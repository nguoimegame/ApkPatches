package app.jaecoo.patches.youtube

import app.morphe.patcher.patch.PatchException

/**
 * Our build number on top of the vanced.to YouTube version, in the resource file below. Raise it by one whenever the
 * YouTube extension or patches change: the patched APK's versionName becomes `<upstream>.<revision>` (21.35.448.2),
 * so jstore offers the new build as an update, and tools/upstream.py names the release `youtube-...-r<revision>`, so
 * the daily workflow rebuilds without force_rebuild.
 */
internal const val YOUTUBE_REVISION_RESOURCE = "app/jaecoo/patches/youtube/revision.txt"

private object YouTubeRevisionResource

internal val YOUTUBE_REVISION: Int by lazy {
    val text = YouTubeRevisionResource::class.java.classLoader.getResourceAsStream(YOUTUBE_REVISION_RESOURCE)
        ?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?: throw PatchException("Missing bundled $YOUTUBE_REVISION_RESOURCE")
    parseYouTubeRevision(text)
}

internal fun parseYouTubeRevision(text: String): Int =
    text.trim().toIntOrNull()?.takeIf { it > 0 }
        ?: throw PatchException("$YOUTUBE_REVISION_RESOURCE must hold a positive number, got '${text.trim()}'")

/** `21.35.448` + 2 = `21.35.448.2`. The upstream name must be a plain literal, not a resource reference. */
internal fun youTubeVersionName(upstream: String, revision: Int): String {
    val name = upstream.trim()
    if (name.isEmpty() || name.startsWith("@")) {
        throw PatchException("Unexpected android:versionName '$upstream' in YouTube's manifest")
    }
    return "$name.$revision"
}
