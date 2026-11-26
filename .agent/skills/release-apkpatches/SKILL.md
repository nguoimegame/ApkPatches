---
name: release-apkpatches
description: Use when preparing a new patches-*.mpp release, updating patches-list.json, checking branch promotion (beta to main), or auditing the repo before tagging/publishing
---

# Release & Pre-Publish Checklist for ApkPatches

## 1. Security & Artifact Audit (Mandatory)

Verify no secrets, signing keys, or copyrighted binaries are staged or tracked:
```powershell
git status --short
git ls-files | Select-String -Pattern "\.(jks|keystore|p12|key|apk|xapk|apks|apkm|mpp)$|password\.txt|morphe-data/|work/"
```
Must return **empty**. Confirm `.claude/skills/` stays ignored in `.gitignore`.

## 2. License & Branding Audit (GPL-3.0 + Morphe Section 7)

- Confirm `LICENSE` and `NOTICE` are intact.
- Confirm no Kotlin/Java package name in `patches/` or `extensions/` contains `morphe` or `revanced` (only target app package constants like `app.morphe.android.apps.maps` in docs/comments).
- Confirm no GPL code from `ApkPatches` was copied into `../JaecooApp` or `../JaecooAssistant`.

## 3. Full Verification Gate

Run all automated checks before tagging or exporting `.mpp`:
```powershell
./gradlew check
./gradlew buildAndroid
python -I -m unittest discover -s tools -p "test_*.py"
```
Optional metadata list (do not hand-edit `patches-list.json`; generate via Gradle):
```powershell
./gradlew :patches:generatePatchesList
```
(`PatchListGeneratorKt` reads `patches/build/libs/*.mpp` and writes `patches-list.json` at repo root.)

## 4. Branch & Release Process (Jaecoo Ecosystem)

Follow the 5-repo release flow (`../JaecooApp/docs/release-process.md`):
- Develop and verify on **`beta`** first; create release tags on **`beta`** only.
- Promote to **`main`** only after verification on the target car/emulator; never bypass `beta`.
- Verify `version` in `gradle.properties` matches the intended release tag.

## 5. Hand-off to `japp.cloud` (`JaecooServer`)

Uploading patched APKs/XAPKs to `japp.cloud` is done manually (outside this repo's CI). When handing off a new patched APK/XAPK:
- Report exact filename, version, certificate SHA-256, and whether it overwrites the previous store build cleanly or requires a one-time uninstall.
- Confirm `docs/<app>.md` and `README.md` reflect the released version and whether on-car verification has been completed.
