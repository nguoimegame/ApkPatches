extension {
    name = "extensions/tiktok.mpe"
}

android {
    namespace = "app.jaecoo.extension.tiktok"
    buildFeatures {
        aidl = true
    }
    lint {
        // media3's NotificationUtil (unused here) trips this.
        disable += "NotificationPermission"
        // This detector crashes on the reflective field lookups of TikTokApi.
        disable += setOf("BlockedPrivateApi", "DiscouragedPrivateApi", "PrivateApi", "SoonBlockedPrivateApi")
    }
    buildTypes {
        release {
            proguardFile("proguard-rules.pro")
        }
    }
}

dependencies {
    // The YouTube extension's ExoPlayer, moved under app/jaecoo/. Built by tools/media3-relocate; not committed.
    implementation(files("../youtube/libs/media3-relocated.jar"))
    testImplementation(libs.junit)
}
