---
name: navinfo-contract-sync
description: Use when modifying NavInfoClient.java, VietmapTap.java, VietmapManeuvers.java, VietmapPatches.kt, or Google Maps package names shared with JaecooApp or JaecooAssistant
---

# NavInfo Contract & Cross-Repo Sync

## Overview

`ApkPatches` is a **GPL-3.0** repository that integrates with the non-GPL `JaecooApp` (and `JaecooAssistant`) strictly through runtime IPC contracts—never by copying GPL code into `JaecooApp`.

## Boundary Map

| Artifact in `ApkPatches` | Coupled Target in Sibling Repo | Sync Rule |
| :--- | :--- | :--- |
| `extensions/vietmap/src/main/java/com/example/jaecooapp/navinfo/client/NavInfoClient.java` | `../JaecooApp/tools/navinfo/NavInfoClient.java` | **Original lives in `JaecooApp`.** Keep both files byte-for-byte identical. Edit the original in `JaecooApp` first, then copy here (never copy GPL code back to `JaecooApp`). |
| `VietmapTap.java` / `VietmapManeuvers.java` bundle keys & maneuver enum names | `../JaecooApp/docs/navinfo-contract.md` & `NavContract.kt` | Authority `content://com.example.jaecooapp.navinfo`, method `"snapshot"`, version `"1"`, `MAX_ICON_BYTES = 65_536`, and all `Maneuver` names must match `NavContract`. |
| `patches/.../vietmap/VietmapPatches.kt` (`<queries>`) | `JaecooApp` package `com.example.jaecooapp` | Required on Android 11+ (`targetSdk >= 30`) or `ContentResolver.call` fails with `Unknown authority`. |
| `docs/googlemaps.md` & `GoogleMapsPatches.kt` | `JaecooApp` `NavApps` & `JaecooAssistant` | Community GmsCore patch renames Google Maps to `app.morphe.android.apps.maps`. Do not change target package name without updating `JaecooApp` and `JaecooAssistant`. |

## Checklist Before Editing a Boundary

1. Read `../JaecooApp/docs/navinfo-contract.md` (and `../SYSTEM_MAP.md` if touching another app).
2. Diff `NavInfoClient.java` against `../JaecooApp/tools/navinfo/NavInfoClient.java` before and after edits:
   ```powershell
   git diff --no-index "..\JaecooApp\tools\navinfo\NavInfoClient.java" "extensions\vietmap\src\main\java\com\example\jaecooapp\navinfo\client\NavInfoClient.java"
   ```
   (Only the leading comment line may differ if intentional; prefer keeping them identical.)
3. If adding new Vietmap `iconId` mappings in `VietmapManeuvers.java` (discovered from `"unknown maneuver"` lines in `JaecooServer/logserver` remote logs), add unit test cases in `extensions/vietmap/src/test/java/com/example/jaecooapp/vietmaptap/VietmapManeuversJUnitTest.java`.
4. Run `./gradlew :extensions:vietmap:test check` to verify maneuver tests and Android API 26 checks pass.
5. **GPL-3.0 check:** Confirm zero files from `ApkPatches` (except non-GPL `NavInfoClient.java` whose original is in `JaecooApp`) were copied into `JaecooApp` or `JaecooAssistant`.
