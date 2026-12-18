// Top-level build file - declares (but does not apply) the plugins used by
// the app module, pinned to versions known to work together:
//   Kotlin 2.0.21 + the matching org.jetbrains.kotlin.plugin.compose
//   (Kotlin 2.0's own Compose Compiler Gradle plugin - this is what
//   removes the old need to hand-pick a "Compose Compiler extension
//   version" that matched your Kotlin version; the plugin version IS the
//   Kotlin version now, so there's nothing to look up) + AGP 8.5.2, which
//   wants Gradle 8.7+ (see gradle/wrapper/gradle-wrapper.properties).
//
// If Android Studio's Gradle sync suggests upgrading any of these, that's
// fine to accept - the important thing is that all three stay mutually
// compatible, which Android Studio's own upgrade assistant handles well.
plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false
    // Reads google-services.json at build time and generates the Firebase
    // config the SDK auto-initializes from (FirebaseInitProvider). Only the
    // :app module applies it; here it's declared-but-not-applied so the
    // version is pinned in one place.
    id("com.google.gms.google-services") version "4.4.2" apply false
}
