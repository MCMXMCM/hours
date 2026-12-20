// AGP's built-in Kotlin compiles the app; the core is plain Kotlin for the JVM, so that its tests read the bundled
// editions without a device. The Compose compiler plugin, at the Kotlin version in the catalog, brings that version of
// the Kotlin Gradle plugin with it.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
