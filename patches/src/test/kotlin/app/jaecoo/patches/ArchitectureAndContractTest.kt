package app.jaecoo.patches

import app.jaecoo.patches.chatgpt.WRAPPED
import app.jaecoo.patches.chatgpt.chatGptMicrogPatch
import app.jaecoo.patches.chatgpt.chatGptMinSdkPatch
import app.jaecoo.patches.chatgpt.chatGptNoVibratorPatch
import app.jaecoo.patches.googlemaps.googleMapsClusterChromePatch
import app.jaecoo.patches.shared.Constants
import app.jaecoo.patches.shared.cluster.clusterChromePatch
import app.jaecoo.patches.vietmap.vietmapNavInfoPatch
import app.jaecoo.patches.waze.wazeAutomotiveFixPatch
import app.jaecoo.patches.waze.wazeClusterChromePatch
import app.jaecoo.patches.waze.wazeLanguagesPatch
import app.jaecoo.patches.waze.wazeVoiceClipLanguagePatch
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ArchitectureAndContractTest {

    private val repoRoot: File by lazy {
        val cwd = File(".").canonicalFile
        if (File(cwd, "settings.gradle.kts").isFile) cwd else cwd.parentFile
    }

    @Test
    fun noPackageDeclarationUsesMorpheOrRevancedBranding() {
        // Hard Rule #1: GPL-3.0 + Morphe Section 7 — never use morphe/revanced in our own package names.
        val sourceRoots = listOf(
            File(repoRoot, "patches/src/main"),
            File(repoRoot, "extensions/cluster/src/main"),
            File(repoRoot, "extensions/vietmap/src/main"),
            File(repoRoot, "extensions/chatgpt/src/main"),
        )
        val packageLine = Regex("""^\s*package\s+([A-Za-z0-9_.]+)""", RegexOption.MULTILINE)
        val violations = mutableListOf<String>()
        for (root in sourceRoots) {
            assertTrue(root.isDirectory, "Expected source root ${root.path}")
            root.walkTopDown()
                .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
                .forEach { file ->
                    val pkg = packageLine.find(file.readText())?.groupValues?.get(1).orEmpty()
                    if (pkg.contains("morphe", ignoreCase = true) || pkg.contains("revanced", ignoreCase = true)) {
                        violations += "${file.relativeTo(repoRoot)}: package $pkg"
                    }
                }
        }
        assertEquals(emptyList(), violations, "Forbidden branding in package names")
    }

    @Test
    fun navInfoClientCopyMatchesJaecooAppOriginalWhenSiblingRepoPresent() {
        // Hard Rule #3: extensions/vietmap/.../NavInfoClient.java must stay byte-for-byte synced
        // (after its 1-line provenance header) with ../JaecooApp/tools/navinfo/NavInfoClient.java.
        val localCopy = File(
            repoRoot,
            "extensions/vietmap/src/main/java/com/example/jaecooapp/navinfo/client/NavInfoClient.java",
        )
        assertTrue(localCopy.isFile, "Missing local NavInfoClient.java at ${localCopy.path}")
        val localLines = localCopy.readLines()
        assertTrue(
            localLines.first().startsWith("// Copy of JaecooApp/tools/navinfo/NavInfoClient.java"),
            "NavInfoClient.java must keep its provenance comment on line 1",
        )

        val siblingOriginal = File(repoRoot.parentFile, "JaecooApp/tools/navinfo/NavInfoClient.java")
        if (siblingOriginal.isFile) {
            val expectedBody = siblingOriginal.readLines().joinToString("\n").trimEnd()
            val actualBody = localLines.drop(1).joinToString("\n").trimEnd()
            assertEquals(
                expectedBody,
                actualBody,
                "NavInfoClient.java drifted from ../JaecooApp/tools/navinfo/NavInfoClient.java",
            )
        }
    }

    @Test
    fun safeVibratorJavaAndSafeVibratorCallsStayInExactSync() {
        val safeVibratorJava = File(
            repoRoot,
            "extensions/chatgpt/src/main/java/app/jaecoo/extension/chatgpt/SafeVibrator.java",
        )
        assertTrue(safeVibratorJava.isFile, "Missing SafeVibrator.java")
        val methodRegex = Regex("""public\s+static\s+\S+\s+(\w+)\s*\(([^)]*)\)""")
        val typeMap = mapOf(
            "long" to "J",
            "long[]" to "[J",
            "int" to "I",
            "int[]" to "[I",
            "AudioAttributes" to "Landroid/media/AudioAttributes;",
            "VibrationEffect" to "Landroid/os/VibrationEffect;",
        )

        val javaWrapped = methodRegex.findAll(safeVibratorJava.readText()).map { match ->
            val name = match.groupValues[1]
            val params = match.groupValues[2]
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            assertTrue(
                params.firstOrNull()?.startsWith("Vibrator ") == true,
                "First parameter of SafeVibrator.$name must be Vibrator",
            )
            val descriptors = params.drop(1).joinToString("") { param ->
                val javaType = param.substringBeforeLast(" ").trim()
                typeMap[javaType] ?: error("Unmapped Java parameter type '$javaType' in SafeVibrator.$name")
            }
            "$name($descriptors)"
        }.toSet()

        assertEquals(WRAPPED, javaWrapped, "WRAPPED in SafeVibratorCalls.kt must match SafeVibrator.java 1-to-1")
    }

    @Test
    fun clusterChromePatchRejectsInvalidResourceEntryNames() {
        assertFailsWith<IllegalArgumentException> {
            clusterChromePatch(
                name = "Empty ids",
                compatibility = Constants.COMPATIBILITY_WAZE,
                applicationClass = "Lcom/waze/mobile/WazeMobileApplication;",
                hiddenIds = emptyList(),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            clusterChromePatch(
                name = "Smali injection attempt",
                compatibility = Constants.COMPATIBILITY_WAZE,
                applicationClass = "Lcom/waze/mobile/WazeMobileApplication;",
                hiddenIds = listOf("validId", "bad\"id"),
            )
        }
        assertFailsWith<IllegalArgumentException> {
            clusterChromePatch(
                name = "Smali injection attempt in tags",
                compatibility = Constants.COMPATIBILITY_WAZE,
                applicationClass = "Lcom/waze/mobile/WazeMobileApplication;",
                hiddenIds = listOf("validId"),
                hiddenTags = listOf("gw_map_overlay_layer", "bad\"tag"),
            )
        }
    }

    @Test
    fun allRegisteredPatchesHaveCompleteMetadata() {
        val patches = listOf(
            wazeAutomotiveFixPatch,
            wazeClusterChromePatch,
            wazeLanguagesPatch,
            wazeVoiceClipLanguagePatch,
            googleMapsClusterChromePatch,
            vietmapNavInfoPatch,
            chatGptNoVibratorPatch,
            chatGptMinSdkPatch,
            chatGptMicrogPatch,
        )
        assertEquals(9, patches.map { it.name }.distinct().size, "Patch names must be unique")
        for (patch in patches) {
            assertTrue(!patch.name.isNullOrBlank(), "Patch name must not be blank")
            assertTrue(!patch.description.isNullOrBlank(), "Patch '${patch.name}' must have a description")
            assertTrue(patch.default, "Patch '${patch.name}' should be enabled by default")
            val compat = patch.compatibility
            assertTrue(!compat.isNullOrEmpty(), "Patch '${patch.name}' must declare compatibility")
        }
    }
}
