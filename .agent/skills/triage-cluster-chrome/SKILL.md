---
name: triage-cluster-chrome
description: Use when unwanted UI still appears on the instrument cluster, a hidden view fails to restore on the main screen, or when discovering new view IDs for Waze or Google Maps
---

# Triage ClusterChrome View Hiding

## How `ClusterChrome` Works

- `ClusterChrome` (`extensions/cluster/src/main/java/app/jaecoo/extension/cluster/ClusterChrome.java`) hooks `ActivityLifecycleCallbacks` + `ViewTreeObserver.OnGlobalLayoutListener`.
- Secondary display condition: `displayId != Display.DEFAULT_DISPLAY` (never hardcode display 2; J7/J5 head units may assign different IDs).
- `HideState` records the **latest visibility set by the app** before setting `View.GONE` (avoiding layout loops by never touching views already `GONE`), and restores that visibility when the window returns to `Display.DEFAULT_DISPLAY`.
- `ClusterChrome.collect` stops descending once a matched view ID is found (its children hide with it).

## 1. Capture the Secondary-Display View Tree

First time an Activity appears on a non-default display, `ClusterChrome` dumps the full view hierarchy once under tag `ApkPatches`:
```powershell
adb logcat -s ApkPatches
```
Look for:
- `cluster chrome installed` and `cluster chrome configured, N ids` — confirms the hook and ID list ran.
- `id not in this app: <name>` — ID in `WAZE_HIDDEN_IDS` / `MAPS_HIDDEN_IDS` does not exist in this APK version.
- `dump begin <Activity>` … `dump <depth> <ClassName> <idName> <W>x<H> vis=<0|4|8> [desc="..."]` … `dump end`.

If the view only appears later (e.g., after starting navigation in Google Maps, after the one-time dump already ran), capture live with UIAutomator:
```powershell
adb shell uiautomator dump --display <display_id> /sdcard/cluster_view.xml
adb pull /sdcard/cluster_view.xml
```

## 2. Classify the Unwanted UI Element

| Case | How to recognize | Action |
| :--- | :--- | :--- |
| **Standard View with ID** | `dump` or `uiautomator` shows a stable resource entry name (not `-` or `#hex`) | Add the entry name to `WAZE_HIDDEN_IDS` (`WazePatches.kt`) or `MAPS_HIDDEN_IDS` (`GoogleMapsPatches.kt`). Prefer the outermost container that does not wrap map/navigation content. |
| **`<merge>` root layout** | Layout XML has an ID on `<merge>` (e.g., Waze `NavBar`), so `LayoutInflater` drops it and `dump` never shows that ID | Hide its direct child containers instead (as Waze does with `navBarHovBar`, `laneGuidanceView`, `navBarContentContainer`). |
| **Jetpack Compose surface** | Element sits inside `ComposeView` / `AndroidComposeView` with `-` (no view ID) | Do not hook Compose internals unless explicitly requested by the user; document the limitation in `docs/<app>.md`. |

## 3. Hard Safety Rules

- **Never alter the main display (`Display.DEFAULT_DISPLAY`).** If a view stays hidden after returning to the main screen, inspect `HideState.java` and add a regression test in `extensions/cluster/src/test/java/app/jaecoo/extension/cluster/HideStateTest.java`.
- **Never hide required navigation info** unless the user explicitly requested it (e.g., Waze keeps the ETA bar; turn bar hiding was explicitly requested 2026-11-26).
- Run `./gradlew :extensions:cluster:test check` after any change.
