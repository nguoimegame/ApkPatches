---
name: upgrade-target-app
description: Use when a newer APKPure APK/XAPK version of Waze, VIETMAP LIVE, Google Maps, or ChatGPT arrives and fingerprints, view IDs, or Compatibility targets need updating
---

# Upgrade a Target App Version

## 1. Diff Bytecode Before Changing Any Patch

Extract `classes*.dex` from the old and new APK/base-APK into two temporary folders (never inside the repo) and inspect with `tools/dex.py`:

| App | What to check in the new DEX |
| :--- | :--- |
| **Waze** | `python -I -X utf8 tools/dex.py meth "CommonUtils;->isAutomotiveOS" classes*.dex` and confirm `WazeMobileApplication.onCreate` still exists. |
| **VIETMAP LIVE** | `python -I -X utf8 tools/dex.py meth "MainActivity;->onMethodCall" classes*.dex` and search strings (`updateSpeedLimit`, `updateUpcommingAlerts`, `updateManeuver`) to confirm Flutter channel names did not change. |
| **Google Maps** | Confirm `GoogleMapsApplication` still exists and check whether it gained an `onCreate` or still requires `atConstructorEnd = true`. **Stop and inform the user** if the community GmsCore bundle (`D:/Jaecoo/patches-1.2.0.mpp`) does not support the new Maps version—do not silently drop microG compatibility. |
| **ChatGPT** | `python -I -X utf8 tools/dex.py call "Landroid/os/Vibrator;->" classes*.dex` — check if any new `Vibrator` method is called that is missing from `WRAPPED` in `SafeVibratorCalls.kt` and `SafeVibrator.java`. Also check `minSdkVersion` via `aapt2 dump badging`. |

## 2. Check Resource IDs (Waze & Google Maps)

For apps using `ClusterChrome`, dump resource IDs from the new APK and verify every ID in `WAZE_HIDDEN_IDS` / `MAPS_HIDDEN_IDS` still exists:
```powershell
aapt2 dump resources <new.apk> | Select-String "id/"
```
Remember: renamed apps (Google Maps → `app.morphe.android.apps.maps`) resolve IDs against their original resource package (`ClusterChrome.resourcePackage`), and missing IDs are skipped safely with log `id not in this app: <name>`.

## 3. Update `Constants.kt` & Patch Code

1. Update `targets` in `patches/src/main/kotlin/app/jaecoo/patches/shared/Constants.kt` (keep the `ApkFileType` accurate: `APK` for ChatGPT because `patch_bundle.py` passes only the base APK).
2. If ChatGPT calls a new `Vibrator` method, add the wrapper to **both** `extensions/chatgpt/.../SafeVibrator.java` (null-safe) and `WRAPPED` in `patches/.../chatgpt/SafeVibratorCalls.kt`, plus unit tests in `SafeVibratorTest.java` and `SafeVibratorCallsTest.kt`.
3. Run:
   ```powershell
   ./gradlew check buildAndroid
   ```

## 4. Patch & Verify Overwrite Compatibility

1. Patch the new APK/XAPK using the **exact same keystore and alias** documented in `build-and-patch-apk` so cars can install over the existing app without wiping data/login.
2. Verify certificate SHA-256 matches the previous build (`apksigner verify --print-certs`).
3. For XAPK bundles (`tools/patch_bundle.py`), confirm exit code `0` (all patches applied, zero resource IDs shifted, all splits match base `minSdkVersion` and certificate).
4. Run emulator smoke tests (`test-patched-apk-emulator`).
5. Update `README.md` and `docs/<app>.md` with the new version, static/emulator results, and mark on-car status as untested until verified on the car.
