package app.jaecoo.patches.waze

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_WAZE
import app.jaecoo.patches.shared.carapp.carAppHostPatch
import app.jaecoo.patches.shared.cluster.clusterChromePatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.patch
import app.morphe.patcher.string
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
 * View ids from the Waze resources (aapt2 dump); see docs/waze.md.
 * The turn bar (com.waze.navbar.f, layout `navbar`) has no id of its own: `NavBar` sits on the
 * layout's <merge> tag, which LayoutInflater drops, so its three children are hidden instead.
 * `mainContainer` is the root of `eta_main_bar_layout` (portrait & landscape) and
 * `eta_control_panel_layout`, hiding the entire bottom ETA bar and its background.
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
    "alerter",
    "mainContainer",
    "main_bar_content_container",
    "minimizedEtaBarLayout",
    "compactEtaBar",
    "pillViewContainer",
    "leftMenuButtonContainer",
    "rightMenuButtonContainer",
    "imgEndNavButton",
    "dragHandle",
)

/**
 * String View tags added programmatically by WazeMod (`com.waze.gw.Gateway`) without XML resource
 * ids: `gw_map_overlay_layer` is the parent FrameLayout holding `float_speedo` (speed limit sign),
 * `upcoming_alert_rail`, `map_overspeed_vignette`, `overspeed_mute_button`,
 * `wazemod_custom_alert_banner`, `google_maps_nav_button`, and `parking_sign`. Individual tags are
 * also listed as fallbacks in case `Gateway.mapOverlayRoot` falls back to `android.R.id.content`.
 */
private val WAZE_HIDDEN_TAGS = listOf(
    "gw_map_overlay_layer",
    "float_speedo",
    "upcoming_alert_rail",
    "wazemod_custom_alert_banner",
)

/**
 * Waze's idle search sheet ("Where to?" / StartStateSheet) is a Jetpack Compose composable inside
 * `mainContentCompose` with no View id or tag of its own. Returning before `startRestartGroup`
 * when on a secondary display hides the entire search sheet cleanly without disturbing the Compose
 * slot table, and it reappears when the window returns to the main screen.
 */
private val wazeHideStartStateSheetPatch = patch {
    execute {
        Fingerprint(
            returnType = "V",
            parameters = listOf("L", "Landroidx/compose/ui/Modifier;", "Landroidx/compose/runtime/Composer;", "I"),
            filters = listOf(
                string(
                    "com.waze.main_screen.StartStateSheet (StartStateSheet.kt:",
                    comparison = StringComparisonType.STARTS_WITH,
                ),
            ),
        ).method.addInstructions(
            0,
            """
                invoke-static/range { p2 .. p2 }, Lapp/jaecoo/extension/cluster/ClusterChrome;->isOnSecondaryDisplay(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :show_start_state
                return-void
                :show_start_state
            """.trimIndent(),
        )
    }
}

@Suppress("unused")
val wazeClusterChromePatch = clusterChromePatch(
    name = "Waze cluster chrome",
    compatibility = COMPATIBILITY_WAZE,
    applicationClass = "Lcom/waze/mobile/WazeMobileApplication;",
    hiddenIds = WAZE_HIDDEN_IDS,
    hiddenTags = WAZE_HIDDEN_TAGS,
    dependsOnPatches = listOf(wazeHideStartStateSheetPatch),
)

/**
 * Lets JaecooApp host Waze's Android Auto screen (`com.waze.car_lib.WazeCarAppService`) so a
 * JLauncher card can show the Waze map. See docs/waze.md.
 */
@Suppress("unused")
val wazeCarAppHostPatch = carAppHostPatch(
    name = "Waze car app host",
    compatibility = COMPATIBILITY_WAZE,
)
