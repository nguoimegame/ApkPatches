extension {
    name = "extensions/vietmap.mpe"
}

android {
    namespace = "com.example.jaecooapp.vietmaptap"

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
