package app.jaecoo.patches.vietmap

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_VIETMAP
import app.jaecoo.patches.shared.carapp.carAppHostPatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.patch
import org.w3c.dom.Document

private const val JAECOOAPP_PACKAGE = "com.example.jaecooapp"

/** Ensures `<queries><package android:name="[packageName]"/></queries>` exists once in [manifest]. */
internal fun ensureQueriesPackage(manifest: Document, packageName: String) {
    val root = manifest.documentElement
    val queries = root.getElementsByTagName("queries").item(0)
        ?: root.appendChild(manifest.createElement("queries"))
    val alreadyThere = (0 until queries.childNodes.length).any {
        val node = queries.childNodes.item(it)
        node.nodeName == "package" &&
            node.attributes?.getNamedItem("android:name")?.nodeValue == packageName
    }
    if (!alreadyThere) {
        queries.appendChild(
            manifest.createElement("package").apply { setAttribute("android:name", packageName) },
        )
    }
}

/** Android 11+ hides JaecooApp's provider from Vietmap unless its manifest lists the package. */
private val vietmapQueriesPatch = patch {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            ensureQueriesPackage(manifest, JAECOOAPP_PACKAGE)
        }
    }
}

/**
 * Vietmap 3.4.4 sends every value of its floating window through MainActivity.onMethodCall.
 * The call at the top of it lets VietmapTap turn them into the navinfo contract and send them to
 * JaecooApp (docs/navinfo-contract.md, docs/vietmap.md).
 */
@Suppress("unused")
val vietmapNavInfoPatch = patch(
    name = "Vietmap navinfo",
    description = "Send speed limit, alerts and turns of Vietmap to JaecooApp.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_VIETMAP)

    dependsOn(vietmapQueriesPatch)

    extendWith("extensions/vietmap.mpe")

    execute {
        Fingerprint(
            definingClass = "Lvn/vietmap/live/MainActivity;",
            name = "onMethodCall",
            returnType = "V",
            parameters = listOf("L", "L"),
        ).method.addInstructions(
            0,
            """
                invoke-static/range { p0 .. p1 }, Lcom/example/jaecooapp/vietmaptap/VietmapTap;->onCall(Landroid/content/Context;Ljava/lang/Object;)V
            """,
        )
    }
}

/**
 * Lets JaecooApp host VIETMAP LIVE's Android Auto screen (`VIETMAPLiveAndroidAutoService`) so a
 * JLauncher card can show the Vietmap map. See docs/vietmap.md.
 */
@Suppress("unused")
val vietmapCarAppHostPatch = carAppHostPatch(
    name = "Vietmap car app host",
    compatibility = COMPATIBILITY_VIETMAP,
)
