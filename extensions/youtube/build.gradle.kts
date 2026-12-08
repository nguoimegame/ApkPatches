extension {
    name = "extensions/youtube.mpe"
}

android {
    namespace = "app.jaecoo.extension.youtube"
    buildFeatures {
        aidl = true
    }
    lint {
        // media3's NotificationUtil (unused here) trips this; YouTube itself holds the permission.
        disable += "NotificationPermission"
    }
    buildTypes {
        release {
            proguardFile("proguard-rules.pro")
        }
    }
}

dependencies {
    // ExoPlayer (media3) + Guava moved under app/jaecoo/ (YouTube has its own androidx.media3 and Guava
    // classes). Built by tools/media3-relocate; the jar is not committed.
    implementation(files("libs/media3-relocated.jar"))
    testImplementation(libs.junit)
    // Real org.json for JVM tests (android.jar only has stubs).
    testImplementation("org.json:json:20240303")
}
