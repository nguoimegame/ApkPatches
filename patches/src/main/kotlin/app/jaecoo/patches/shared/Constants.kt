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

    /**
     * Google Maps from APKPure (package com.google.android.apps.maps). The microG patch of the
     * community bundle renames it to app.morphe.android.apps.maps; this one runs before the rename.
     */
    val COMPATIBILITY_GOOGLE_MAPS = Compatibility(
        name = "Google Maps",
        packageName = "com.google.android.apps.maps",
        apkFileType = ApkFileType.APK,
        appIconColor = 0x34A853,
        targets = listOf(
            AppTarget(version = "26.38.01.980791571"),
            AppTarget(version = "26.47.01.1022347503"),
            AppTarget(version = "26.49.00.1032234246"),
        ),
    )

    /** VIETMAP LIVE 3.4.4 (APKPure xapk). */
    val COMPATIBILITY_VIETMAP = Compatibility(
        name = "VIETMAP LIVE",
        packageName = "vn.vietmap.live",
        apkFileType = ApkFileType.XAPK,
        appIconColor = 0x1565C0,
        targets = listOf(AppTarget(version = "3.4.4")),
    )

    /**
     * ChatGPT 1.2026.307 / 1.2026.328 (APKPure xapk). tools/patch_bundle.py hands the CLI the base APK on its
     * own (splits kept apart), so the patch sees a plain APK.
     */
    val COMPATIBILITY_CHATGPT = Compatibility(
        name = "ChatGPT",
        packageName = "com.openai.chatgpt",
        apkFileType = ApkFileType.APK,
        appIconColor = 0x10A37F,
        targets = listOf(AppTarget(version = "1.2026.307"), AppTarget(version = "1.2026.328")),
    )
}
