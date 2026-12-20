# Hours for Android

The Android app uses Kotlin and Jetpack Compose. The `app` module contains
the reader, cantor guide, calendar, search, settings and home screen widgets.
The `core` module reads both editions, verifies the Office texts and supplies
the reader and cantor guide. The application ID is `com.matthewmccarty.hours`.
The Kotlin packages retain the namespace `com.matthewmccarty.neumes`.

## Building

Use macOS with Xcode, Android Studio and the Android SDK for API 37.
The app runs on Android API 26 and later. Run `git lfs pull` at the repository
root, then open the `android` directory in Android Studio and run **app**.

From the command line, with the SDK in its usual location, run

```sh
cd android
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
./gradlew :app:assembleDebug
```

Use `:app:installDebug` to install on a device or emulator.
The preview variant uses release optimizations and a debug signature.
The release variant is unsigned. These builds use Android’s default icon
in place of the store artwork.

## Shared resources

Gradle takes the two Roman editions, shared catalog, Missals, Kyriale,
Guide to Chant and licenses from `../HoursApp/Resources`. It gathers the
About images from the iOS asset catalog. It uses the Swift programs in
`../web-app/scripts` to export the rubrics guides and record the harp notes
from the same sound bank the iOS app plays.

The Gradle version catalog in `gradle/libs.versions.toml` pins the libraries,
including the Kotlin packages of [gabc-parser](https://github.com/MCMXMCM/gabc-parser).
Gradle obtains these from JitPack. To use a local checkout, set
`gabcParser.dir=/path/to/gabc-parser/kotlin` in `local.properties`.

See [NOTICE.md](../NOTICE.md) for the source of the chant and
[THIRD_PARTY_NOTICES.md](../THIRD_PARTY_NOTICES.md) for acknowledgements.
