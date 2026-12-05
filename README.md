# Scribble Pad

A tiny black-on-white scribble pad for Android phones and tablets. Write with a stylus or a finger, tap **Save**, and the page is stored as a PNG named after the moment you saved it, for example `scribble-pad-2026-10-01-14-30-05.png`.

It runs on Android 8.0 and newer and targets Android 17 (API 37), so it behaves like a current app on Android 16 phones such as the Moto G Stylus 2025.

## Using it

| Button | What it does |
| --- | --- |
| Undo | Removes the last stroke. |
| Clear | Wipes the page. Clear can't be undone, so save first. |
| Save | Saves the page to your folder. The first time, it asks you to pick the folder. |
| Save to… | Picks a different folder, then saves there. On an empty page it only sets the folder. |

Saving leaves the page on screen, so you can keep writing or tap Clear to start the next note. The PNG is exactly the paper area you see, black ink on white, at the screen's resolution. A blank page is never saved.

The folder picker is Android's own, so the app needs no storage permission, and any folder the picker offers works, including SD cards and cloud apps that support folders. Android doesn't let apps use the top level of a storage device or the Download folder itself, so create a folder in the picker (for example `Documents/Notes`) and choose that. The app remembers the folder until you pick another one.

If a save fails, for example because the folder was deleted, a message says so and the page stays as it was. Use Save to… to choose a folder again.

## Install on your phone

You need the latest stable [Android Studio](https://developer.android.com/studio). It must support Android Gradle Plugin 9.4.

1. Open this folder in Android Studio and let the Gradle sync finish. Android Studio fetches Gradle 9.8.0 and the Android 17 SDK platform if they're missing; accept the SDK license if it asks.
2. On the phone, enable Developer options (Settings > About phone, tap Build number seven times), turn on USB debugging or Wireless debugging, and connect the phone.
3. Open View > Tool Windows > Build Variants and set the app module to `release`. The release build is optimized by R8, so ink feels noticeably smoother than in the debug build.
4. Press Run.

The release build is signed with Android Studio's debug key, so it installs without extra setup. That's fine for your own devices. Publishing the app would need your own signing key and an application ID that doesn't start with `com.example`, which Google Play rejects.

### Command line

The Gradle wrapper scripts aren't included because Android Studio doesn't need them. To build from a terminal, install Gradle 9.6 or newer, open the project in Android Studio once so `local.properties` points at your SDK, and run `gradle wrapper --gradle-version 9.8.0` in this folder. After that, `./gradlew installRelease` builds and installs onto the connected phone.

## Keeping it up to date

Everything that changes with new releases lives in three files:

- `gradle/libs.versions.toml`: Android Gradle Plugin, Kotlin, the Compose BOM, Activity, and Core.
- `gradle/wrapper/gradle-wrapper.properties`: the Gradle version.
- `app/build.gradle.kts`: `compileSdk` and `targetSdk`.

A routine that works well in Android Studio:

1. Run Tools > AGP Upgrade Assistant. It moves the Android Gradle Plugin to the newest version and raises Gradle when the new plugin needs it.
2. Update the remaining entries in `gradle/libs.versions.toml`. Android Studio highlights outdated versions there. The Compose compiler plugin always uses the `kotlin` version, so the two can't drift apart.
3. When a new Android version comes out, run Tools > Android SDK Upgrade Assistant, raise `compileSdk` and `targetSdk` to the new API level, and review that release's behavior changes for apps targeting it. The assistant walks through them, and they're also listed at [developer.android.com/about/versions](https://developer.android.com/about/versions).
4. Build the release variant, draw something, save it, and check the PNG.

There's one module, three libraries, no tests, and no annotation processing, so most upgrades are just version bumps. If the project lives on GitHub, Dependabot or Renovate can watch `gradle/libs.versions.toml` and open pull requests when new versions appear.

## Customizing

- File name prefix, ink width (`3.dp`), and button labels: `app/src/main/java/com/example/scribblepad/Pad.kt`.
- App name: `app/src/main/AndroidManifest.xml`.
- Application ID and version: `app/build.gradle.kts`.

## Limitations

- There's no palm rejection. Only the first finger or pen to touch the paper draws, so a palm that lands first makes a mark. Undo removes it.
- With gesture navigation, a stroke that starts right at the left or right edge of the screen is taken as Back.
- The page lives in memory. It survives rotation, folding, resizing, and switching apps, but if Android closes the app in the background, unsaved strokes are gone.
- Strokes keep their screen position, so after rotating, ink outside the new paper area is hidden, and left out of saves, until you rotate back.
- One page at a time. Saved PNGs can't be reopened for editing.

See [docs/architecture.md](docs/architecture.md) for how the app works.
