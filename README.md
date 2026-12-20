# Hours

Hours is an app for praying the Roman Divine Office under the 1960 rubrics
on iPhone, iPad, Android and the web.

The app presents all eight canonical hours in Latin with optional English,
native Gregorian notation, a cantor guide for learning chants, a liturgical
calendar, the Mass of each day, and Home Screen widgets. Settings also offers
a Roman 1954 edition, an offline Guide to Chant, and a rubrics reference.

Hours is available from the
[App Store](https://apps.apple.com/us/app/hours-roman-breviary/id6794589632)
and [Google Play](https://play.google.com/store/apps/details?id=com.matthewmccarty.hours).
See [horarum.com/about](https://horarum.com/about) for product information.

## What is included

This checkout includes the iOS reader changes prepared for build 83.
For the source and databases of a particular build of Hours 1.2.6,
see [Source by build](#source-by-build).

The repository includes

- The SwiftUI app, shared core and widgets for iPhone and iPad
- The Kotlin and Jetpack Compose app, core and widgets in [android](android/)
- Gregorian notation and chant-playback code
- The bundled offline office databases and Missals, exactly as shipped
- Source and provenance for the included GPL chant transcriptions
- The web app served at [liturgia.horarum.com](https://liturgia.horarum.com),
  in `web-app`, with the modules it builds in from beside it

The Xcode project, targets, and Swift modules use the **Hours** name
throughout.

Chant is parsed and engraved by
[gabc-parser](https://github.com/MCMXMCM/gabc-parser), under the MIT license.
Xcode fetches its Swift package at the revision pinned in
`Hours.xcodeproj/project.xcworkspace/xcshareddata/swiftpm/Package.resolved`.
Gradle obtains the Kotlin libraries at the version in
`android/gradle/libs.versions.toml`, and the web app installs its TypeScript
package at the release tag pinned in
`web-app/package.json`.

The tooling that assembles the office databases and Missals from their
sources is not part of this repository, nor are the tests and development
tools. The databases are published in the form the app ships, and
[Content](Content/README.md) carries the editable GABC of every GPL-covered
chant they contain, with a description of how a score is stored.
The store icons are omitted. The iOS build has no app icon and the Android
build uses the system icon.

## Source by build

The apps share the databases in `HoursApp/Resources`. Choose the revision
for your build before running `git lfs pull` and `make check-gpl-source`.
Each revision contains the matching databases, GABC files and manifests.

| Hours | iOS build | Android version code | Revision |
| --- | --- | --- | --- |
| 1.2.6 | 82 | — | [`a671f26`](https://github.com/MCMXMCM/hours/tree/a671f262bf0b1ca2678a65ec8efa3d571819bc0a) |
| 1.2.6 | 81 | 14 | [`46eb93d`](https://github.com/MCMXMCM/hours/tree/46eb93d59eb0b1ea2d520a304fcfcc14b8d491ea) |
| 1.2.6 | 80 | 13 | [`25dbfc8`](https://github.com/MCMXMCM/hours/tree/25dbfc84a916800864d95931fedd892708f10dcd) |

The Android source is unchanged since version code 14. Building it from
this revision includes the later corrections to the Office and Mass.

## Project status

The bundled Roman 1960 corpus contains all eight canonical hours for every
civil date from 2025-01-01 through 2284-12-31. It is perennial: under fixed
rubrics a civil year's Office follows from the date of Easter and the length
of the year, so the database stores one civil year of each such year type (59
years) and reads any other year from the stored year of its type. The years
2025–2036 are the window that has been reviewed.

The Roman 1954 corpus covers the same dates in the same way, from the pinned
Divinum Officium `Divino Afflatu - 1954` source, with chant from the printed
books where that source has none. It is a source edition: its offices keep
the imported order, and its independent liturgical and musical review is
pending.

The Missals of the two editions, under `HoursApp/Resources/Missal`, give the
Mass of every day of the same years, from Divinum Officium's Missal, with the
chant of the Graduale Romanum and the settings of the Kyriale from GregoBase.
Their independent liturgical and musical review is pending.

## Building

Install Git LFS and fetch the databases and harp sound bank before building
any of the apps.

```sh
git lfs pull
```

### iOS

With Xcode 27.1 or later and Swift 6.4 or later, run

```sh
make build
```

The first build fetches the gabc-parser package from GitHub.

### Android

After `git lfs pull`, open `android` in Android Studio on macOS or follow the
[command-line build instructions](android/README.md). The build uses Xcode
for the shared guides and harp recordings.

### GPL chant source

With Node.js 24 or later, verify the editable scores against the databases.

```sh
make check-gpl-source
```

### Web app

On macOS with Node.js 24 or later, run

```sh
cd web-app
npm ci
npm run build
```

The web app reads the Office and the Mass from a separate corpus exported
from the databases and Missals. The exporter is outside this repository.
See [web-app/README.md](web-app/README.md) for details.

## License

Hours is released under the
[GNU General Public License version 3](LICENSE).

Copyright and corresponding-source details are in [NOTICE.md](NOTICE.md).
Third-party copyrights, licenses, and acknowledgements are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
