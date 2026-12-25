package app.jaecoo.patches.shared

import app.morphe.patcher.patch.PatchException

/**
 * Our build number on top of an upstream app version, kept in a bundled resource file. The patched APK's
 * versionName becomes `<upstream>.<revision>`, so jstore offers a rebuilt APK of one upstream version as an update.
 */
internal fun loadRevision(resource: String): Int {
    val text = PatchRevision::class.java.classLoader.getResourceAsStream(resource)
        ?.use { it.readBytes().toString(Charsets.UTF_8) }
        ?: throw PatchException("Missing bundled $resource")
    return parseRevision(text, resource)
}

private object PatchRevision

internal fun parseRevision(text: String, resource: String): Int =
    text.trim().toIntOrNull()?.takeIf { it > 0 }
        ?: throw PatchException("$resource must hold a positive number, got '${text.trim()}'")

/** `21.35.448` + 2 = `21.35.448.2`; [modVersion], when given, goes in between. The upstream name must be a plain literal, not a resource reference. */
internal fun revisedVersionName(upstream: String, revision: Int, modVersion: String? = null): String {
    val name = upstream.trim()
    if (name.isEmpty() || name.startsWith("@")) {
        throw PatchException("Unexpected android:versionName '$upstream' in the manifest")
    }
    return listOfNotNull(name, modVersion, revision).joinToString(".")
}
