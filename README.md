# Scribble Pad

A tiny black-on-white scribble pad for Android phones and tablets. Write with a stylus or a finger, tap **Save**, and the page is stored as a PNG named after the moment you saved it, for example `scribble-pad-2026-10-01-14-30-05.png`. Each PNG carries the date, time, time zone and, if you allow it, the location where it was saved.

It runs on Android 8.0 and newer and targets Android 17 (API 37), so it behaves like a current app on Android 16 and 17 phones such as the Moto G Stylus 2025. It is fully offline: no internet permission, no Google Play Services, no analytics. Releases are published on GitHub for [Obtainium](https://github.com/ImranR98/Obtainium).

## Using it

| Button | What it does |
| --- | --- |
| Undo | Removes the last stroke. |
| Clear | Wipes the page. Clear can't be undone, so save first. |
| Location | Turns location tagging on (✓ Location) or off. Turning it on asks for location permission if needed. |
| Save to… | Picks a different folder, then saves there. On an empty page it only sets the folder. |
| Save | Saves the page to your folder. The first time, it asks you to pick the folder. |

The first time you save a page with ink on it, Android asks whether Scribble Pad may use your location. Allow it to tag saves with where they were made, or deny it to leave location out. Either way you can change your mind later with the Location button. If Android won't show the question again, allow location for Scribble Pad in the system settings.

Saving leaves the page on screen, so you can keep writing or tap Clear to start the next note. The PNG is exactly the paper area you see, black ink on white, at the screen's resolution. A blank page is never saved.

The page is kept when you leave the app, swipe it away from Recents, or Android closes it in the background. It's still there the next time you open Scribble Pad, until you tap Clear.

The folder picker is Android's own, so the app needs no storage permission, and any folder the picker offers works, including SD cards and cloud apps that support folders. Android doesn't let apps use the top level of a storage device or the Download folder itself, so create a folder in the picker (for example `Documents/Notes`) and choose that. The app remembers the folder until you pick another one.

If a save fails, for example because the folder was deleted, a message says so, no partial file is left behind, and the page stays as it was. Use Save to… to choose a folder again.

## What's in a saved PNG

Everything is written in the places image tools look for it, so file managers, photo apps, `exiftool`, digiKam and Adobe apps all find the same values.

| Where | What |
| --- | --- |
| `eXIf` chunk (EXIF) | `DateTime`, `DateTimeOriginal` and `DateTimeDigitized` in local time, `OffsetTime*` with the time zone offset, `Software`, and with location: GPS latitude, longitude, altitude, horizontal accuracy, map datum, and the UTC date and time of the fix. |
| `iTXt` chunk (XMP) | `xmp:CreateDate`, `xmp:ModifyDate`, `photoshop:DateCreated`, `exif:DateTimeOriginal` with the offset, `xmp:CreatorTool`, and the same GPS values. |
| `tIME` chunk | The save time in UTC, PNG's own modification time. |
| `tEXt` chunks | `Creation Time` (for example `Thu, 1 Oct 2026 14:30:05 -0400`) and `Software`. |

The location is the freshest one Android can give within a few seconds: a fix from the last two minutes, a new one, or one up to 30 minutes old as a last resort. If there's none, the page is saved without location and the message says so. Scribble Pad asks only Android's own location service. On some phones that service uses Wi-Fi or mobile networks to work out where you are, but the app itself never goes online.

To see the metadata on a computer, run `exiftool -a -G1 scribble-pad-….png`.

## Install with Obtainium

1. Install Obtainium, tap **Add app**, and enter `https://github.com/kusl/scribblepad`.
2. Obtainium picks the `.apk` from the latest GitHub release. Install it.
3. Obtainium checks for new releases and offers updates. Every push to `master` publishes one.

Every release is signed with the same key, and Android refuses an update signed with any other key, so you only need to check the first install. Each release's notes list the SHA-256 fingerprint of the signing certificate. Compare it with what [AppVerifier](https://github.com/soupslurpr/AppVerifier) shows for the installed app, or run `apksigner verify --print-certs scribblepad-….apk` on a computer. Each release also has a `.sha256` file for checking the download with `sha256sum -c`.

Signing certificate SHA-256: see the notes of the first release, then record it here.

## Build from source

You need the latest stable [Android Studio](https://developer.android.com/studio). It must support Android Gradle Plugin 9.5.

1. Open this folder in Android Studio and let the Gradle sync finish. Android Studio fetches Gradle 9.9.3 and the Android 17.1 (API 37.1) SDK platform if they're missing; accept the SDK license if it asks.
2. On the phone, enable Developer options (Settings > About phone, tap Build number seven times), turn on USB debugging or Wireless debugging, and connect the phone.
3. Open View > Tool Windows > Build Variants and set the app module to `release`. The release build is optimized by R8, so ink feels noticeably smoother than in the debug build.
4. Press Run.

A local release build is signed with Android Studio's debug key, so it installs without extra setup. Android won't update a debug-signed install with a GitHub release (or the other way round) because the keys differ; uninstall first when switching, after saving your page.

### Command line

The Gradle wrapper is included. With JDK 17 or newer installed (the Gradle daemon runs on JDK 25, which Gradle downloads if it finds none):

```bash
./gradlew testDebugUnitTest   # unit and Compose UI tests, on the JVM
./gradlew installRelease      # build and install onto the connected phone
```

To sign a local build with the release key, set the same variables CI uses:

```bash
export KEYSTORE_FILE=/path/to/release.keystore KEYSTORE_PASSWORD=… KEY_ALIAS=… KEY_PASSWORD=…
./gradlew assembleRelease
```

## Releases

Two GitHub Actions workflows live in `.github/workflows/`:

- `release.yml` runs on every push to `master` and on demand. It runs the tests, builds one universal APK with R8 and resource shrinking, signs it with the release key, and publishes a full GitHub release with the APK, its `.sha256` file, and the certificate fingerprint in the notes. The version code is the workflow's run number, so it only goes up, and the version name is the UTC date plus the run number, for example `2026.12.05.14`. The release is tagged `v2026.12.05.14`.
- `pr-check.yml` runs the tests and a release build on pull requests to `master`, without signing secrets or publishing.

Signing uses four repository secrets:

| Secret | Contents |
| --- | --- |
| `KEYSTORE_BASE64` | The keystore file, base64-encoded: `base64 -w0 release.keystore` |
| `KEYSTORE_PASSWORD` | The keystore's password |
| `KEY_ALIAS` | The key's alias in the keystore |
| `KEY_PASSWORD` | The key's password |

The release workflow stops if `KEYSTORE_BASE64` is missing instead of publishing an APK signed with some other key. Keep a backup of the keystore and its passwords: without them, no future release can update installed copies.

This repository uses SHA-256 object IDs. `actions/checkout` handles SHA-256 repositories from v6.0.3 on, and the workflows use v7.

## Keeping it up to date

Dependabot (`.github/dependabot.yml`) checks the Gradle dependencies, the Gradle wrapper, and the GitHub Actions every week and opens grouped pull requests, which `pr-check.yml` tests.

Everything that changes with new releases lives in four files:

- `gradle/libs.versions.toml`: Android Gradle Plugin, Kotlin, the Compose BOM, Activity, Core, Lifecycle, JUnit and Robolectric.
- `gradle/wrapper/gradle-wrapper.properties`: the Gradle version.
- `app/build.gradle.kts`: `compileSdk` (including its `minorApiLevel`) and `targetSdk`.
- `.github/workflows/*.yml`: the action versions.

To update by hand in Android Studio:

1. Run Tools > AGP Upgrade Assistant. It moves the Android Gradle Plugin to the newest version and raises Gradle when the new plugin needs it.
2. Update the remaining entries in `gradle/libs.versions.toml`. Android Studio highlights outdated versions there. The Compose compiler plugin always uses the `kotlin` version, so the two can't drift apart.
3. When a new Android version comes out, run Tools > Android SDK Upgrade Assistant, raise `compileSdk` and `targetSdk` to the new API level, and review that release's behavior changes for apps targeting it. They're listed at [developer.android.com/about/versions](https://developer.android.com/about/versions).
   If a library update fails `checkDebugAarMetadata` asking for a newer minor SDK (for example 37.2), raise `minorApiLevel` in `compileSdk`; `targetSdk` doesn't change.
4. Run `./gradlew testDebugUnitTest`, build the release variant, draw something, save it, and check the PNG and its metadata.

The build already follows what AGP 10 will require: built-in Kotlin, the new DSL with no opt-out flags, `androidComponents {}` instead of the legacy variant API, no kapt, and lazy providers that work with the configuration cache, which is on.

## Customizing

- File name prefix: `fileName` in `app/src/main/java/com/github/kusl/scribblepad/ScribbleMetadata.kt`.
- Ink width (`3.dp`) and button labels: `app/src/main/java/com/github/kusl/scribblepad/Pad.kt`.
- Which metadata is written: `PngMetadata.kt`, `Exif.kt` and `Xmp.kt` in the same folder.
- App name: `app/src/main/AndroidManifest.xml`.
- Application ID: `app/build.gradle.kts`. Changing it makes a separate app that can't update this one.

## Limitations

- There's no palm rejection. Only the first finger or pen to touch the paper draws, so a palm that lands first makes a mark. Undo removes it.
- With gesture navigation, a stroke that starts right at the left or right edge of the screen is taken as Back.
- The page is written to the app's private storage when you leave the app. If the app crashes, strokes since you last left it are lost.
- Strokes keep their screen position, so after rotating, ink outside the new paper area is hidden, and left out of saves, until you rotate back.
- One page at a time. Saved PNGs can't be reopened for editing.

See [docs/architecture.md](docs/architecture.md) for how the app works.
