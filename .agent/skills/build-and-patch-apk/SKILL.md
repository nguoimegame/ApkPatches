---
name: build-and-patch-apk
description: Use when building patches-*.mpp, patching Waze, VIETMAP LIVE, Google Maps, or ChatGPT APKs/XAPKs, upgrading a target app version, or verifying patched APK signatures and resource IDs
---

# Build and Patch APK

## Prerequisites (Windows / PowerShell or Bash)

- JDK 21+ (Android Studio JBR works: `C:/Program Files/Android/Android Studio/jbr`).
- `ANDROID_HOME` pointing to Android SDK (`$LOCALAPPDATA/Android/Sdk`), with `build-tools` (`aapt2`, `zipalign`, `apksigner.jar`).
- GitHub Packages token with `read:packages` scope (`gh auth refresh -h github.com -s read:packages`).
- Morphe CLI: `D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar`.

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:GITHUB_ACTOR = "nguoimegame"
$env:GITHUB_TOKEN = (gh auth token)
```

## 1. Build and Verify `.mpp`

```powershell
./gradlew check
./gradlew buildAndroid
```

Output: `patches/build/libs/patches-<version>.mpp` (currently `patches-1.0.0.mpp`).

## 2. Keystore and Patch Matrix

Never change a keystore or alias for an app already installed on cars—doing so forces uninstall and wipes user data/login. Never commit keystores or passwords.

| App | Package | Keystore | Alias / Notes | Bundle mode |
| :--- | :--- | :--- | :--- | :--- |
| **Waze (WazeMod 5.24.5.0)** | `com.waze` | `D:/Jaecoo/morphe-data/morphe.keystore` | BKS default (`Morphe` / `Morphe`), SHA-256 `ad0c2d82…1ecc` | Single APK via Morphe CLI |
| **Google Maps (26.38.01.980791571)** | `com.google.android.apps.maps` → `app.morphe.android.apps.maps` | `D:/Jaecoo/gmaps-morphe.keystore` | BKS default (`Morphe` / `Morphe`), SHA-256 `69c93cdd…ccb28`; **must run together with** `D:/Jaecoo/patches-1.5.0.mpp` | Single APK via Morphe CLI |
| **VIETMAP LIVE (3.4.4)** | `vn.vietmap.live` | `D:/Jaecoo/vietmap-patch/vietmap-patch.jks` | Alias `vietmap-patch`, SHA-256 `7a11cf3d…4375` | Single APK via CLI (or XAPK splits via `patch_bundle.py`) |
| **ChatGPT (1.2026.307)** | `com.openai.chatgpt` | `D:/Jaecoo/chatgpt_work/ks.jks` | PKCS12, alias `chatgpt`, SHA-256 `ad891c27…fe20` | **XAPK keeping splits** via `tools/patch_bundle.py` |

## 3. Patch Commands

### Waze (single APK)
```bash
java -jar D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar patch \
  --patches=patches/build/libs/patches-1.0.0.mpp \
  --keystore=D:/Jaecoo/morphe-data/morphe.keystore \
  --out=D:/Jaecoo/apkpatches-out/waze.apk \
  <Waze_Mod.apk>
```

### Google Maps (with community GmsCore bundle)
Patch the original APKPure `com.google.android.apps.maps` APK; pass both `.mpp` files:
```bash
java -jar D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar patch \
  --patches=D:/Jaecoo/patches-1.5.0.mpp \
  --disable="Navigation speech and TTS startup" \
  --patches=patches/build/libs/patches-1.0.0.mpp \
  --keystore=D:/Jaecoo/gmaps-morphe.keystore \
  --out=D:/Jaecoo/apkpatches-out/maps.apk \
  "D:/Jaecoo/Google+Maps_26.38.01.980791571_APKPure.apk"
```

### VIETMAP LIVE
Use the `arm64-v8a` XAPK (`...3.4.4_APKPure (1).xapk`) for the car; `armeabi-v7a` only for x86 emulator testing:
```bash
java -jar D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar patch \
  --patches=patches/build/libs/patches-1.0.0.mpp \
  --keystore=D:/Jaecoo/vietmap-patch/vietmap-patch.jks \
  --keystore-password=<password> \
  --keystore-entry-alias=vietmap-patch \
  --keystore-entry-password=<password> \
  --enable="Vietmap navinfo" --exclusive \
  --out=D:/Jaecoo/apkpatches-out/vietmap-arm64.apk \
  "D:/Jaecoo/VIETMAP+LIVE+-+MiMi+AI_3.4.4_APKPure (1).xapk"
```

### ChatGPT (XAPK preserving splits)
Morphe CLI merges XAPKs into one APK. Use `tools/patch_bundle.py` to patch only the base APK, lower split `minSdkVersion` to match, verify resource IDs did not shift, and re-sign all APKs with the same certificate:
```powershell
$env:APKPATCHES_KS_PASS = "<password>"
python -I tools/patch_bundle.py D:/Jaecoo/ChatGPT_1.2026.307_APKPure.xapk `
  --patches patches/build/libs/patches-1.0.0.mpp `
  --keystore D:/Jaecoo/chatgpt_work/ks.jks --alias chatgpt `
  --out D:/Jaecoo/apkpatches-out/chatgpt.xapk
```

## 4. Static Verification After Patching

> **Important (`hdpi` on 160 dpi head units):** `aapt2 optimize --target-densities hdpi` (`tools/patch_apk.py --target-densities hdpi`) only strips non-hdpi bitmap resources to shrink APK size—it does **not** change runtime `densityDpi`. Whenever a user asks to patch an APK to `hdpi` so icons/UI scale 1.5× larger on a 160 dpi head unit, you MUST also hook `app.jaecoo.extension.cluster.DensityOverride.wrap(Context)` (in `extensions/cluster.mpe`) in the main Activity's `attachBaseContext(Context)` before `super.attachBaseContext(ctx)`.

1. **CLI log**: Confirm every expected patch printed `Applied` and zero `Skipping` / `SEVERE` lines (`patch_bundle.py` checks this automatically and exits 5 on failure).
2. **Certificate SHA-256**: Verify with `apksigner verify --print-certs <out.apk>` that the digest matches the table above.
3. **Bytecode spot-check**: Extract `classes*.dex` into a temp dir and verify with `tools/dex.py`:
   - Waze: `python -I -X utf8 tools/dex.py meth "CommonUtils;->isAutomotiveOS" classes*.dex` returns `const/4 v0, 0; return v0`.
   - ChatGPT: `python -I -X utf8 tools/dex.py call "Landroid/os/Vibrator;->" classes*.dex` only shows callers inside `Lapp/jaecoo/extension/chatgpt/SafeVibrator;`.
4. **Update docs**: Record new target version, certificate check, and test status in `docs/<app>.md` and `patches/.../shared/Constants.kt`.
