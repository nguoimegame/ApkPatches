// Builds ../../extensions/youtube/libs/media3-relocated.jar: ExoPlayer (media3) and its libraries moved
// under app/jaecoo/ so they never clash with the androidx.media3 / Guava classes YouTube already has.
// Run: ../../gradlew -p tools/media3-relocate relocate   (needs internet the first time)
import com.github.jengelman.gradle.plugins.shadow.tasks.ShadowJar

plugins {
    base
    id("com.gradleup.shadow") version "9.6.1"
}

val media3Version = "1.11.1"
val aars: Configuration by configurations.creating {
    attributes {
        attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.ANDROID))
    }
}

dependencies {
    aars("androidx.media3:media3-exoplayer:$media3Version")
}

val classesJars by tasks.registering(Sync::class) {
    into(layout.buildDirectory.dir("classes-jars"))
    aars.resolvedConfiguration.resolvedArtifacts.forEach { a ->
        if (a.extension == "aar") {
            from(zipTree(a.file)) {
                include("classes.jar")
                rename { "${a.name}.jar" }
            }
        } else if (a.extension == "jar") {
            from(a.file)
        }
    }
}

val relocate by tasks.registering(ShadowJar::class) {
    dependsOn(classesJars)
    archiveFileName.set("media3-relocated.jar")
    destinationDirectory.set(rootDir.resolve("../../extensions/youtube/libs"))
    from(classesJars.map { it.destinationDir.listFiles()!!.map { f -> zipTree(f) } })
    exclude("META-INF/**", "**/package-info.class", "**/*.kotlin_module")
    exclude("org/checkerframework/**", "com/google/errorprone/**", "javax/annotation/**", "org/jspecify/**", "kotlin/**", "org/intellij/**", "org/jetbrains/**")
    relocate("androidx.media3", "app.jaecoo.media3")
    relocate("com.google.common", "app.jaecoo.guava")
    relocate("com.google.thirdparty", "app.jaecoo.guava.thirdparty")
    relocate("androidx", "app.jaecoo.androidx")
}
