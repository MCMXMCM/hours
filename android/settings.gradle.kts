pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        mavenCentral()
        // gabc-parser's Kotlin libraries, which JitPack builds from its tags, as Swift Package Manager takes the
        // package from them on iOS.
        maven("https://jitpack.io") {
            content { includeGroupByRegex("com\\.github\\.MCMXMCM.*") }
        }
    }
}

rootProject.name = "Hours"

// HoursCore's counterpart (plain Kotlin, its tests on the JVM) and the app.
include(":core", ":app")

// A checkout of gabc-parser's Kotlin libraries, named in local.properties (`gabcParser.dir=/path/to/gabc-parser/kotlin`),
// builds in place of the published ones, to work on the two together.
java.util.Properties().apply {
    file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}.getProperty("gabcParser.dir")?.let { includeBuild(it) }
