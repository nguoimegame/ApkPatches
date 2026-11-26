---
name: test-patched-apk-emulator
description: Use when installing, launching, crash-testing, or dumping secondary-display view IDs for patched Waze, Vietmap, Google Maps, or ChatGPT APKs/XAPKs on Android emulators
---

# Test Patched APKs on Emulator

## 1. Standard AVDs

No single x86 emulator runs all four apps. Pick the AVD matching the app under test (`~/.android/avd`):

| AVD | Image | Use For | Known Limits |
| :--- | :--- | :--- | :--- |
| `C5Automative` | API 30 `google_apis` x86_64 + `libndk_translation` (ARM64 translation) | **ChatGPT** (full launch check); **Waze & Vietmap** install-only check | Waze & Vietmap arm64 crash with `SIGILL` in `libndk_translation` 0.2.2 (unsupported ARM SIMD)—not a patch bug. Maps conflicts with system Google Maps `sharedUserId`. |
| `Automative12` | API 31 `android-automotive` x86_64 (no ARM translation) | **Google Maps** (has x86_64 native libs) | Requires microG (`app.revanced.android.gms`) installed first; runs under `--user 10`. |

Boot and wait until ready (Windows full SDK paths if not on `PATH`):
```powershell
$ADB = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
$EMU = "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe"
Start-Process $EMU -ArgumentList "-avd C5Automative -no-snapshot-save -no-boot-anim"
& $ADB wait-for-device
# Poll until: (& $ADB shell getprop sys.boot_completed).Trim() -eq "1"
```

> For Vietmap `armeabi-v7a` on `C5Automative`, pass `-gpu swiftshader_indirect -feature GLESDynamicVersion` so Mapbox gets OpenGL ES 3.

## 2. Install & Launch

- **Single APK:**
  ```powershell
  & $ADB install -r <out.apk>
  ```
- **XAPK (keeps splits, e.g., ChatGPT):** extract all `*.apk` files to a temporary directory and install together:
  ```powershell
  & $ADB install-multiple -r base.apk config.arm64_v8a.apk config.en.apk config.mdpi.apk
  ```
- **Google Maps on `Automative12` (Android Automotive multi-user):**
  ```powershell
  & $ADB shell am start --user 10 -n app.morphe.android.apps.maps/com.google.android.maps.MapsActivity
  ```

## 3. Verify Runtime & Crashes

Always check **both** Java exceptions and native crashes:
```powershell
& $ADB logcat -d -s AndroidRuntime:E
& $ADB logcat -d -b crash
```

Extension-specific log tags:
- **ClusterChrome (Waze, Google Maps):** `& $ADB logcat -s ApkPatches`
  - Expect `cluster chrome installed` on app start.
  - Missing IDs in the target version log `id not in this app` (skipped safely, never crash).
- **Vietmap navinfo:** `& $ADB logcat -s JaecooTap`
  - Expect `started, sending to JaecooApp` then `JaecooApp reached` (when `JaecooApp` is installed).
- **ChatGPT vibrator:** Emulators usually expose a virtual vibrator (`getSystemService(Vibrator) != null`), so emulator testing only proves the patched XAPK installs on API 30 and opens without crashing. Null-vibrator behavior is covered by `:extensions:chatgpt:test` (`SafeVibratorTest`) and must be verified on the real car.

## 4. Discovering View IDs for `ClusterChrome`

To find UI elements to hide when an app is projected onto the instrument cluster (secondary display):

1. Launch the app onto a secondary display (or project via `JaecooApp` on the car / simulated display on emulator: `adb shell settings put global overlay_display_devices 1280x720/160`, find display ID via `adb shell dumpsys display`).
2. Start the activity on that display:
   ```powershell
   & $ADB shell am start --display <display_id> -n <package>/<activity>
   ```
3. Capture view hierarchy via either:
   - **Extension dump mode:** `& $ADB logcat -s ApkPatches` (first time an Activity appears on a non-default display, `ClusterChrome` logs `dump` lines with class, resource ID name, bounds, and visibility).
   - **UIAutomator:** `& $ADB shell uiautomator dump --display <display_id> /sdcard/view.xml && & $ADB pull /sdcard/view.xml`
4. Verify return to main display (`Display.DEFAULT_DISPLAY`): every hidden view must restore to its last app-set visibility.

## 5. Recording Verification Status

Always distinguish **static verification**, **emulator verification**, and **on-car verification** in `docs/<app>.md`. Never claim on-car verification from emulator runs alone.
