package app.jaecoo.patches.googlemaps

import app.jaecoo.patches.shared.Constants.COMPATIBILITY_GOOGLE_MAPS
import app.jaecoo.patches.shared.cluster.clusterChromePatch
import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.addInstructionsWithLabels
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.classDefByOrNull
import app.morphe.patcher.patch.document
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.util.smali.ExternalLabel
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.util.logging.Logger

private val logger = Logger.getLogger("ApkPatches.GoogleMaps")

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

/** Stock Maps' package name, which some components also name as their process. */
private const val STOCK_MAPS_PROCESS = "com.google.android.apps.maps"

/**
 * Removes `android:sharedUserId` / `android:sharedUserMaxSdkVersion` (which conflict with any
 * preinstalled stock Maps on Android <= 12) and sets `android:gwpAsanMode="never"` (GWP-ASan
 * triggers SIGSEGV in libandroid_runtime Binder init on Android 11 head units and emulators).
 *
 * Also drops `android:process="com.google.android.apps.maps"`: in stock Maps that is the main
 * process, but once the package is renamed (microG patch) it becomes a second process, where
 * Maps builds only its light startup graph and the Android Auto projection services crash
 * (ClassCastException in the car activity's dependency lookup).
 */
internal fun patchGoogleMapsManifest(manifest: Document) {
    val root = manifest.documentElement
    root.removeAttribute("android:sharedUserId")
    root.removeAttribute("android:sharedUserMaxSdkVersion")
    val application = root.getElementsByTagName("application").item(0) as? Element
        ?: throw PatchException("No <application> in the decoded manifest")
    application.setAttribute("android:gwpAsanMode", "never")

    val components = application.childNodes
    for (i in 0 until components.length) {
        val component = components.item(i) as? Element ?: continue
        if (component.getAttribute("android:process") == STOCK_MAPS_PROCESS) {
            component.removeAttribute("android:process")
        }
    }
}

@Suppress("unused")
val googleMapsHeadUnitManifestPatch = patch(
    name = "Google Maps head unit manifest",
    description = "Remove sharedUserId, disable GWP-ASan and add our build number to versionName.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_MAPS)

    execute {
        document("AndroidManifest.xml").use { manifest ->
            patchGoogleMapsManifest(manifest)
            appendGoogleMapsRevision(manifest, GOOGLE_MAPS_REVISION)
        }
    }
}

/**
 * Maps 26.47+ added an `isGooglePlayServicesAvailable(ctx, 0)` signature check inside
 * `ProviderInstaller.installIfNeeded(Context)` right before `createPackageContext(gmsPkg, 3)`.
 * With MicroG (`app.revanced.android.gms`), that check returns `SERVICE_INVALID` (9), causing
 * `ProviderInstaller` to throw on every TLS socket and leaving map tiles permanently blank.
 */
@Suppress("unused")
val googleMapsProviderInstallerPatch = patch(
    name = "Google Maps provider installer fix",
    description = "Allow ProviderInstaller to load TLS provider from MicroG without Google signature check.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_MAPS)

    execute {
        val method = Fingerprint(
            returnType = "V",
            parameters = listOf("Landroid/content/Context;"),
            strings = listOf(
                "com.google.android.gms.providerinstaller.dynamite",
                "com.google.android.gms.common.security.ProviderInstallerImpl",
                "reportRequestStats2",
            ),
        ).method

        val insns = method.implementation?.instructions?.toList()
            ?: throw PatchException("ProviderInstaller.installIfNeeded has no implementation")

        var patched = 0
        for (i in 0 until insns.size - 2) {
            val call = insns[i]
            if (call.opcode != Opcode.INVOKE_STATIC && call.opcode != Opcode.INVOKE_STATIC_RANGE) continue
            val ref = (call as? ReferenceInstruction)?.reference as? MethodReference ?: continue
            if (ref.returnType != "I" || ref.parameterTypes != listOf("Landroid/content/Context;", "I")) continue

            val move = insns[i + 1]
            val branch = insns[i + 2]
            if (move.opcode != Opcode.MOVE_RESULT || branch.opcode != Opcode.IF_NEZ) continue

            val moveReg = (move as OneRegisterInstruction).registerA
            val branchReg = (branch as OneRegisterInstruction).registerA
            if (moveReg != branchReg) continue

            // Confirm createPackageContext(String, int) follows within the next few instructions.
            val hasCreatePkgCtx = (i + 3 until minOf(insns.size, i + 8)).any { j ->
                val refJ = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                refJ?.definingClass == "Landroid/content/Context;" && refJ.name == "createPackageContext"
            }
            if (!hasCreatePkgCtx) continue

            method.replaceInstruction(i, "nop")
            method.replaceInstruction(i + 1, "const/16 v$moveReg, 0")
            patched++
        }

        if (patched > 0) {
            logger.info("Bypassed $patched GMS availability check(s) in ${method.definingClass}->${method.name}")
        } else {
            logger.info("No pre-createPackageContext GMS check found in ${method.definingClass}->${method.name} (older Maps layout)")
        }
    }
}

@Suppress("unused")
val googleMapsHdpiDensityPatch = patch(
    name = "Google Maps hdpi density",
    description = "Force 240 dpi (hdpi) UI scaling on 160 dpi head unit screens.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_MAPS)

    extendWith("extensions/cluster.mpe")

    execute {
        var current: String? = "Lcom/google/android/maps/MapsActivity;"
        var targetClass: String? = null
        while (current != null && !current.startsWith("Landroid/")) {
            val classDef = classDefByOrNull(current) ?: break
            val hasAttach = classDef.methods.any { m ->
                m.name == "attachBaseContext" &&
                    m.returnType == "V" &&
                    m.parameterTypes == listOf("Landroid/content/Context;")
            }
            if (hasAttach) {
                targetClass = current
                break
            }
            current = classDef.superclass
        }
        if (targetClass == null) {
            throw PatchException("Could not find attachBaseContext(Context) in MapsActivity hierarchy")
        }

        val mutableClass = mutableClassDefBy(targetClass)
        val method = mutableClass.methods.first { m ->
            m.name == "attachBaseContext" &&
                m.returnType == "V" &&
                m.parameterTypes == listOf("Landroid/content/Context;")
        }
        val insns = method.implementation?.instructions?.toList()
            ?: throw PatchException("$targetClass->attachBaseContext has no implementation")

        val superIndex = insns.indexOfLast { insn ->
            if (insn.opcode != Opcode.INVOKE_SUPER && insn.opcode != Opcode.INVOKE_SUPER_RANGE) return@indexOfLast false
            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@indexOfLast false
            ref.name == "attachBaseContext" && ref.parameterTypes == listOf("Landroid/content/Context;")
        }
        if (superIndex < 0) {
            throw PatchException("$targetClass->attachBaseContext has no invoke-super attachBaseContext")
        }

        val superInsn = insns[superIndex]
        val ctxReg = when (superInsn) {
            is FiveRegisterInstruction -> superInsn.registerD
            is RegisterRangeInstruction -> superInsn.startRegister + 1
            else -> throw PatchException("Unsupported invoke-super format in $targetClass->attachBaseContext")
        }

        method.addInstructions(
            superIndex,
            """
                invoke-static/range { v$ctxReg .. v$ctxReg }, Lapp/jaecoo/extension/cluster/DensityOverride;->wrap(Landroid/content/Context;)Landroid/content/Context;
                move-result-object v$ctxReg
            """.trimIndent(),
        )
        logger.info("Hooked hdpi DensityOverride.wrap in $targetClass->attachBaseContext (v$ctxReg)")
    }
}

/**
 * Maps' Android Auto projection services (`GmmCarProjectionService`,
 * `WidescreenWidgetLimitedGmmCarProjectionService`…) draw the car UI into a Surface the caller
 * hands over. Before every call they check the caller: signed by Google, or holding
 * CAPTURE_VIDEO_OUTPUT. This lets JaecooApp through as well (`ProjectionGate.allowed()`), so a
 * JLauncher card can show Maps. See ../JaecooApp/docs/gmaps-embed-research.md.
 */
@Suppress("unused")
val googleMapsProjectionCallerPatch = patch(
    name = "Google Maps projection caller",
    description = "Let JaecooApp use Maps' Android Auto projection services to show the map in a card.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_MAPS)

    extendWith("extensions/cluster.mpe")

    execute {
        val method = Fingerprint(
            returnType = "V",
            parameters = listOf(),
            strings = listOf(
                "projection client manager does not have permission:android.permission.CAPTURE_VIDEO_OUTPUT pid:",
            ),
        ).method
        val implementation = method.implementation
            ?: throw PatchException("Projection caller check has no implementation")
        // v0 must be a local, not the `this` parameter: the check is an instance method.
        val parameterRegisters = 1 + method.parameterTypes.size
        if (implementation.registerCount <= parameterRegisters) {
            throw PatchException("No free register in ${method.definingClass}->${method.name}")
        }

        method.addInstructionsWithLabels(
            0,
            """
                invoke-static {}, Lapp/jaecoo/extension/cluster/ProjectionGate;->allowed()Z
                move-result v0
                if-eqz v0, :maps_check
                return-void
            """.trimIndent(),
            ExternalLabel("maps_check", method.getInstruction(0)),
        )
        logger.info("Hooked ProjectionGate.allowed in ${method.definingClass}->${method.name}")
    }
}

/** Maps' full Android Auto screen, the service JaecooApp binds; its name is not obfuscated. */
private const val CAR_PROJECTION_SERVICE = "Lcom/google/android/apps/gmm/car/GmmCarProjectionService;"

/**
 * The car screen's compass switches between 3D, north-up and route overview, and Maps remembers it
 * across restarts, so one stray tap leaves the map flat. `CarCamera.reset` forgets the choice when
 * the projection service is created, before Maps builds the car screen and reads it.
 */
@Suppress("unused")
val googleMapsCarCameraPatch = patch(
    name = "Google Maps car camera",
    description = "Start Maps' car screen in 3D, in the driving direction, whatever the compass was left on.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GOOGLE_MAPS)

    extendWith("extensions/cluster.mpe")

    execute {
        // onCreate is declared in an obfuscated parent class.
        val owner = generateSequence(classDefByOrNull(CAR_PROJECTION_SERVICE)) { it.superclass?.let(::classDefByOrNull) }
            .firstOrNull { classDef -> classDef.methods.any { it.name == "onCreate" && it.parameterTypes.isEmpty() } }
            ?: throw PatchException("No onCreate in $CAR_PROJECTION_SERVICE or its parents")
        val method = mutableClassDefBy(owner.type).methods.first { it.name == "onCreate" && it.parameterTypes.isEmpty() }
        method.addInstructions(
            0,
            "invoke-static/range { p0 .. p0 }, Lapp/jaecoo/extension/cluster/CarCamera;->reset(Landroid/content/Context;)V",
        )
        logger.info("Hooked CarCamera.reset in ${method.definingClass}->onCreate")
    }
}

@Suppress("unused")
val googleMapsClusterChromePatch = clusterChromePatch(
    name = "Google Maps cluster chrome",
    compatibility = COMPATIBILITY_GOOGLE_MAPS,
    applicationClass = "Lcom/google/android/apps/gmm/base/app/GoogleMapsApplication;",
    atConstructorEnd = true, // the class has no onCreate; its parent is obfuscated
    hiddenIds = MAPS_HIDDEN_IDS,
)
