# Annotations Guava and media3 compile against; not shipped.
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.j2objc.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn org.jspecify.**
-dontwarn kotlin.annotations.jvm.**
# Resources of media3 modules (download notifications) are not shipped; those paths are never used.
-dontwarn app.jaecoo.media3.**.R$*
