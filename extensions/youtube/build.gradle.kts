extension {
    name = "extensions/youtube.mpe"
}

android {
    namespace = "app.jaecoo.extension.youtube"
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
}
