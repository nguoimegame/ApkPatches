package app.jaecoo.patches.shared

import app.morphe.patcher.patch.ApkFileType
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.Compatibility

object Constants {
    /** WazeMod V15.3, a modded Waze. The jconfig build (5.23.0.2) is not a target. */
    val COMPATIBILITY_WAZE = Compatibility(
        name = "Waze",
        packageName = "com.waze",
        apkFileType = ApkFileType.APK,
        appIconColor = 0x33CCFF,
        targets = listOf(AppTarget(version = "5.24.5.0")),
    )
}
