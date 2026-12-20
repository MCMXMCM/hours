import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// HoursCore's counterpart: the models, the editions' SQLite reader, the reader's presentation of an Office, the
// Missal, search and the cantor guide's timing. Plain Kotlin with no Android API, so that its tests run on the JVM
// against the very databases the app bundles.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `java-library`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget = JvmTarget.JVM_17 }
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    api(libs.gabc.parser)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.sqlite)
    // The JVM's natives here, and Android's in the app, which takes the same coordinates.
    implementation(libs.androidx.sqlite.bundled)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
