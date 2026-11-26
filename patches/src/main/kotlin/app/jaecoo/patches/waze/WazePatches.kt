package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.jaecoo.patches.shared.cluster.clusterChromePatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.returnEarly

/**
 * The head unit declares android.hardware.type.automotive, so androidx.car.app thinks Waze runs
 * on Android Automotive and Waze never builds its map (white screen). See docs/waze.md.
 */
@Suppress("unused")
val wazeAutomotiveFixPatch = patch(
    name = "Waze automotive fix",
    description = "Stop Waze from treating the Jaecoo head unit as Android Automotive (white screen).",
    default = true,
) {
    compatibleWith(COMPATIBILITY_WAZE)

    execute {
        Fingerprint(
            definingClass = "Landroidx/car/app/utils/CommonUtils;",
            name = "isAutomotiveOS",
            returnType = "Z",
            parameters = listOf("Landroid/content/Context;"),
        ).method.returnEarly(false)
    }
}

/**
 * View ids from the Waze resources (aapt2 dump); the search bar is not known yet, see docs/waze.md.
 * The turn bar (com.waze.navbar.f, layout `navbar`) has no id of its own: `NavBar` sits on the
 * layout's <merge> tag, which LayoutInflater drops, so its three children are hidden instead.
 */
private val WAZE_HIDDEN_IDS = listOf(
    "navBarHovBar",
    "laneGuidanceView",
    "navBarContentContainer",
    "Speedometer",
    "mainReportButtonContainer",
    "animReportButtonContainer",
    "alerterFrame",
    "alertsContainer",
    "leftMenuButtonContainer",
    "rightMenuButtonContainer",
    "imgEndNavButton",
    "dragHandle",
)

@Suppress("unused")
val wazeClusterChromePatch = clusterChromePatch(
    name = "Waze cluster chrome",
    compatibility = COMPATIBILITY_WAZE,
    applicationClass = "Lcom/waze/mobile/WazeMobileApplication;",
    hiddenIds = WAZE_HIDDEN_IDS,
)
