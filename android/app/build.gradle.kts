import java.io.ByteArrayOutputStream

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    // Keep the Kotlin namespace used by the distributed app.
    namespace = "com.matthewmccarty.neumes"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // The iOS app's bundle identifier.
        applicationId = "com.matthewmccarty.hours"
        minSdk = 26
        targetSdk = 37
        versionCode = 13
        versionName = "1.2.6"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            // The symbols of the native libraries (the bundled SQLite's, Compose's) go with the bundle, by which Google
            // Play reads a crash in them; the libraries themselves are shipped without.
            ndk { debugSymbolLevel = "SYMBOL_TABLE" }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The release build, signed with the debug key, to try on a phone as it will run: shrunk by R8 and not
        // debuggable, which a Compose app is several times faster for. It replaces the debug build, keeping its data.
        create("preview") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        // The harp's recordings are compressed already, and are read in place.
        noCompress += listOf("flac")
    }
}

/**
 * The iOS app's resources are the one source of truth for both apps. The editions, their shared catalog and the
 * Missals are bundled as they are, from `HoursApp/Resources/SharedOffice` and `HoursApp/Resources/Missal`; this
 * gathers the rest the app reads: the Guide to Chant, the licenses and the brand image About shows. (EB Garamond is the
 * copy gabc-parser's lyric font library carries.)
 */
abstract class BundleSharedResources : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: DirectoryProperty

    /** `HoursApp/Assets.xcassets`, whose brand image About shows. */
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val assetCatalog: DirectoryProperty

    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val resDirectory: DirectoryProperty

    @get:Inject
    abstract val files: FileSystemOperations

    @TaskAction
    fun bundle() {
        files.sync {
            from(resources) {
                include("chant-guide.json", "*-LICENSE.txt", "EBGaramond-OFL.txt", "GPL-3.0.txt", "GPL-Chant-NOTICE.txt")
            }
            into(assetsDirectory)
        }
        files.sync {
            into(resDirectory)
            from(assetCatalog.dir("HoursSettingsIcon.imageset")) {
                include("*.png")
                rename { if (it.contains("dark")) "hours_brand_dark.png" else "hours_brand.png" }
                into("drawable-nodpi")
            }
        }
    }
}

/**
 * The Rubrics guides, written in the iOS app as Swift values (`RubricsGuideContent.swift`, `Rubrics1954GuideContent.swift`).
 * They are not copied out by hand: the web app's exporter is compiled together with those two files, unmodified, and
 * the program that results writes each edition's guide as JSON (`guides/rubrics-roman1960.json` …). It needs Xcode's
 * Swift compiler, which the iOS app's own build needs too.
 */
abstract class ExportRubricsGuides : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty

    @get:Internal
    abstract val workDirectory: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun export() {
        val work = workDirectory.get().asFile.apply { mkdirs() }
        val tool = File(work, "export-rubrics-guides")
        exec.exec { commandLine(listOf("xcrun", "swiftc", "-O", "-o", tool.path) + sources.files.map { it.path }) }
        val guides = assetsDirectory.get().dir("guides").asFile.apply { deleteRecursively(); mkdirs() }
        exec.exec {
            commandLine(tool.path, guides.path, "android")
            standardOutput = ByteArrayOutputStream()
        }
    }
}

val exportRubricsGuides = tasks.register<ExportRubricsGuides>("exportRubricsGuides") {
    group = "build"
    description = "Writes the iOS app's Rubrics guides as JSON for the Android build."
    val repository = rootProject.layout.projectDirectory.dir("..")
    // In the order the web app compiles them: the guides, then the exporter.
    sources.from(
        repository.file("HoursApp/RubricsGuideContent.swift"),
        repository.file("HoursApp/Rubrics1954GuideContent.swift"),
        repository.file("web-app/scripts/export-rubrics-guides.swift"),
    )
    assetsDirectory = layout.buildDirectory.dir("generated/neumes/rubrics")
    workDirectory = layout.buildDirectory.dir("tmp/rubrics")
}

/**
 * The cantor guide's harp: one recording of each key, struck and left to ring (`harp/<key>.flac`). iOS plays
 * `ConcertHarp.sf2` through AVAudioUnitSampler; Android has no sampler, so the web app's `render-harp.swift` runs the
 * same sampler, with the same program, tuning and velocity, and keeps what it plays, as the web app does. It needs
 * Xcode's Swift compiler.
 */
abstract class RenderHarp : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val script: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val soundBank: RegularFileProperty

    /** The keys the guide can be asked for at any pitch and register, as the web app renders them. */
    @get:Input
    abstract val keys: Property<String>

    @get:OutputDirectory
    abstract val assetsDirectory: DirectoryProperty

    @get:Internal
    abstract val workDirectory: DirectoryProperty

    @get:Inject
    abstract val exec: ExecOperations

    @TaskAction
    fun render() {
        val work = workDirectory.get().asFile.apply { mkdirs() }
        val tool = File(work, "render-harp")
        exec.exec { commandLine("xcrun", "swiftc", "-O", script.get().asFile.path, "-o", tool.path) }
        val harp = assetsDirectory.get().dir("harp").asFile.apply { deleteRecursively(); mkdirs() }
        val (lowest, highest) = keys.get().split("-")
        exec.exec {
            commandLine(tool.path, soundBank.get().asFile.path, harp.path, lowest, highest)
            standardOutput = ByteArrayOutputStream()
        }
    }
}

val renderHarp = tasks.register<RenderHarp>("renderHarp") {
    group = "build"
    description = "Records the cantor guide's harp, key by key, from the iOS app's sound bank."
    val repository = rootProject.layout.projectDirectory.dir("..")
    script = repository.file("web-app/scripts/render-harp.swift")
    soundBank = repository.file("HoursApp/Resources/ConcertHarp.sf2")
    keys = "33-96"
    assetsDirectory = layout.buildDirectory.dir("generated/neumes/harp")
    workDirectory = layout.buildDirectory.dir("tmp/harp")
}

val iosResources = rootProject.layout.projectDirectory.dir("../HoursApp/Resources")

val bundleSharedResources = tasks.register<BundleSharedResources>("bundleSharedResources") {
    group = "build"
    description = "Gathers the iOS app's Guide to Chant, licenses and brand image into the Android build."
    resources = iosResources
    assetCatalog = rootProject.layout.projectDirectory.dir("../HoursApp/Assets.xcassets")
    assetsDirectory = layout.buildDirectory.dir("generated/neumes/assets")
    resDirectory = layout.buildDirectory.dir("generated/neumes/res")
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(bundleSharedResources, BundleSharedResources::assetsDirectory)
        variant.sources.assets?.addGeneratedSourceDirectory(exportRubricsGuides, ExportRubricsGuides::assetsDirectory)
        variant.sources.assets?.addGeneratedSourceDirectory(renderHarp, RenderHarp::assetsDirectory)
        variant.sources.res?.addGeneratedSourceDirectory(bundleSharedResources, BundleSharedResources::resDirectory)
        // The editions and Missals, in place: each is copied to the app's files once, as SQLite reads a file.
        variant.sources.assets?.addStaticSourceDirectory(iosResources.dir("SharedOffice").asFile.absolutePath)
        variant.sources.assets?.addStaticSourceDirectory(iosResources.dir("Missal").asFile.absolutePath)
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.runtime.retain)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.android)
    // The chant's parser, engraver and drawing.
    implementation(libs.gabc.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.espresso.core)
}
