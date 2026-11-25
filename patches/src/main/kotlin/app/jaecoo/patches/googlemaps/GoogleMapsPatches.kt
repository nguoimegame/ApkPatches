package app.jaecoo.patches.googlemaps

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_GOOGLE_MAPS
import app.jaecoo.patches.shared.cluster.clusterChromePatch

/**
 * View ids to hide on the cluster, read with uiautomator from Google Maps 25.11.01 on display 2
 * (docs/googlemaps.md). Ids missing in 26.38.01 are skipped at run time. The navigation screen
 * has not been dumped yet (the emulator had no internet), so only map-screen ids are listed.
 */
private val MAPS_HIDDEN_IDS = listOf(
    "search_omnibox_container",
    "layers_fab_button",
    "footer_container",
)

@Suppress("unused")
val googleMapsClusterChromePatch = clusterChromePatch(
    name = "Google Maps cluster chrome",
    compatibility = COMPATIBILITY_GOOGLE_MAPS,
    applicationClass = "Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;",
    atConstructorEnd = true, // the class has no onCreate; its parent is obfuscated
    hiddenIds = MAPS_HIDDEN_IDS,
)
