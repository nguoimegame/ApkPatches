---
name: author-morphe-patch
description: Use when writing a new Morphe patch or extension (.mpe), updating fingerprints after an app update, rewriting Dalvik bytecode instructions, or fixing checkAndroidApi / D8 desugar issues
---

# Authoring Morphe Patches & Extensions

## 1. Locating Patch Targets When an App Updates

Use `tools/dex.py` directly on extracted `classes*.dex` files (pure Python, no apktool or JDK needed):

```bash
python -I -X utf8 tools/dex.py str  "android.hardware.type.automotive" classes*.dex   # methods referencing a string
python -I -X utf8 tools/dex.py call "CommonUtils;->isAutomotiveOS"     classes*.dex   # callers of a method
python -I -X utf8 tools/dex.py meth "CommonUtils;->isAutomotiveOS"     classes*.dex   # disassemble a method
```

Prefer **obfuscation-resilient** strategies:
- Fingerprint un-obfuscated Android/library classes (`Landroidx/car/app/utils/CommonUtils;`, `MainActivity.onMethodCall`) or `Application` subclasses.
- For heavily obfuscated apps (like ChatGPT), rewrite calls by **target Android framework API** (e.g., `Landroid/os/Vibrator;`) instead of hardcoding obfuscated caller class names.
- Fail loudly with `PatchException` if 0 matches are rewritten or an unknown framework method signature is encountered, so silent regressions are caught at patch time.

## 2. Adding an Extension (`.mpe`)

1. Create `extensions/<name>/build.gradle.kts` with:
   ```kotlin
   extension {
       name = "extensions/<name>.mpe"
   }
   ```
   and `extensions/<name>/src/main/AndroidManifest.xml`.
2. Put runtime classes under `app.jaecoo.extension.<name>` (never use `morphe` or `revanced` in package names; `extensions/vietmap` keeps `com.example.jaecooapp.*` only for `NavInfoClient` / `VietmapTap`).
3. Keep all extension runtime code **crash-proof**: wrap hooks in `try/catch (Throwable)` and log concisely so an extension bug never crashes the host app.
4. Reference the extension in the Kotlin patch via `extendWith("extensions/<name>.mpe")`.

## 3. Dalvik Bytecode Pitfalls (Learned in This Repo)

### Freeing `p0` when inserting static calls at method entry
When inserting instructions at the start of an instance method that need both `this` (`p0`) and a constant string, call `cloneParameters()` first (see `ClusterChromePatch.kt`):
```kotlin
onCreate.method.cloneParameters().apply {
    addInstructions(
        numberOfParameterRegistersLogical,
        """
            invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->install(Landroid/app/Application;)V
            const-string p0, "$ids"
            invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setIds(Ljava/lang/String;)V
        """,
    )
}
```
Call the method that needs `this` **before** overwriting `p0`.

### Hooking `Application` subclasses without `onCreate`
When an `Application` subclass has no `onCreate` and its parent is obfuscated (e.g., `GoogleMapsApplication`), hook `<init>` immediately before its single trailing `return-void` (`atConstructorEnd = true` in `ClusterChromePatch.kt`). Assert `instructions.count { it.opcode == Opcode.RETURN_VOID } == 1 && instructions.last().opcode == Opcode.RETURN_VOID`.

### Avoiding infinite recursion with D8 synthetic outline classes
When scanning all classes to rewrite calls to an Android API (like `ChatGptPatches.kt` rewriting `Landroid/os/Vibrator;`), **skip the entire extension package prefix** (`Lapp/jaecoo/extension/`), not just the single wrapper class name. D8 desugaring/API-outlining moves API 26+ calls out of `SafeVibrator` into generated classes such as `SafeVibrator$$ExternalSyntheticApiModelOutlineN`; rewriting those causes infinite recursion.

### In-place `invoke-virtual` → `invoke-static` rewrites
Replacing `INVOKE_VIRTUAL` (`35c`) → `INVOKE_STATIC` (`35c`) and `INVOKE_VIRTUAL_RANGE` (`3rc`) → `INVOKE_STATIC_RANGE` (`3rc`) with the receiver as the first static parameter keeps register count, wide-register pairs, `move-result`, instruction size (3 code units), and branch offsets intact.

## 4. Compatibility & Manifest Rules

- Register app metadata in `patches/src/main/kotlin/app/jaecoo/patches/shared/Constants.kt`.
- Note `ApkFileType`: use `ApkFileType.APK` when `tools/patch_bundle.py` feeds only the base APK of an XAPK (as with ChatGPT).
- Manifest XML edits use `document("AndroidManifest.xml").use { ... }`; check idempotency before appending nodes (e.g., `<queries>/<package>`).

## 5. Verification Checklist

1. Add pure-JVM unit tests for bytecode rewrite helpers (`patches/src/test/kotlin/...`) and extension logic (`extensions/<name>/src/test/java/...`).
2. Run `./gradlew check` — this runs all unit tests **and** `checkAndroidApi` (D8 desugar + AnimalSniffer against Android API 26). Fix any non-Android JDK API usage flagged by AnimalSniffer.
3. Run `./gradlew buildAndroid` to verify the `.mpp` archive builds cleanly.
4. If `tools/` was touched, run `python -I -m unittest discover -s tools -p "test_*.py"`.
