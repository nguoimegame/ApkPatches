package app.jaecoo.patches.vietmap

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_VIETMAP
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourcePatch

private const val JAECOOAPP_PACKAGE = "com.example.jaecooapp"

/** Android 11+ hides JaecooApp's provider from Vietmap unless its manifest lists the package. */
private val vietmapQueriesPatch = resourcePatch {
    execute {
        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
            val queries = root.getElementsByTagName("queries").item(0)
                ?: root.appendChild(manifest.createElement("queries"))
            val alreadyThere = (0 until queries.childNodes.length).any {
                val node = queries.childNodes.item(it)
                node.nodeName == "package" &&
                    node.attributes?.getNamedItem("android:name")?.nodeValue == JAECOOAPP_PACKAGE
            }
            if (!alreadyThere) {
                queries.appendChild(
                    manifest.createElement("package").apply { setAttribute("android:name", JAECOOAPP_PACKAGE) },
                )
            }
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
