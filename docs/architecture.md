# Architecture

Scribble Pad is one activity with one Compose screen. There's no navigation, database, settings screen, or dependency injection framework. The app's code is in `app/src/main/java/com/github/kusl/scribblepad/`, and the parts that can run without Android (the PNG metadata writer and the page file format) are plain Kotlin with JVM unit tests.

## Project layout

| Path (under `app/src/main/java/com/github/kusl/scribblepad/`) | Contents |
| --- | --- |
| `ScribblePadApp.kt` | The `Application`, which owns the page file and settings and a scope that outlives the activity; `Settings`, which remembers the location choice; `versionName()`. |
| `MainActivity.kt` | Sets up the window, shows `PadScreen`, and saves the page in `onStop`. |
| `PadViewModel.kt` | Holds the page and the location setting, restores the page at start, and persists it on request. |
| `Pad.kt` | `PadScreen`, which wires saving, the folder picker and location permission, and `Pad`, the stateless toolbar and paper with the touch handling. |
| `PageStore.kt` | `PageStore`, the private file that keeps the unsaved page, and `StrokeCodec`, its binary format. |
| `Locator.kt` | Gets a location fix from the platform `LocationManager`. |
| `PngExporter.kt` | Encodes the page as PNG, adds metadata, and writes it into the chosen folder. |
| `ScribbleMetadata.kt` | `ScribbleMetadata` and `GeoFix`, what goes into a file, and `fileName`. |
| `PngMetadata.kt`, `Exif.kt`, `Xmp.kt` | Write the date, time and location into the PNG. |

| Other paths | Contents |
| --- | --- |
| `app/src/main/AndroidManifest.xml` | The application class, launcher activity, app name, icon, theme, and the two optional location permissions. No internet permission. |
| `app/src/main/res/` | Adaptive launcher icon with a monochrome layer for themed icons, and the squiggle drawn on it. |
| `app/src/test/` | JVM unit tests and Robolectric Compose UI tests. |
| `.github/` | Release and pull request workflows, and Dependabot. |
| `settings.gradle.kts`, `app/build.gradle.kts`, `gradle/`, `gradlew` | Build setup, described at the end of this document. |

## The page

`PadViewModel.strokes` is the whole document: a `SnapshotStateList` of strokes, where each stroke is a list of `Offset` points in pixels, measured from the top-left corner of the paper. The stroke being drawn is itself a `SnapshotStateList`, and points are appended while the pen moves.

Both levels are Compose snapshot state and are read only inside the canvas's draw block, so adding a point invalidates just the drawing of the canvas. Nothing recomposes while you write. That's why the page is snapshot state rather than a `StateFlow` of immutable lists, which would copy the page on every point. Everything else follows unidirectional data flow: the location setting is a `StateFlow` from `Settings`, and `Pad` only reports button presses through callbacks.

The list lives in a `ViewModel`, so it survives everything that recreates the activity: rotation, folding and unfolding, window resizing, and switching between light and dark theme.

### Keeping the page

The page used to live only in memory, so swiping the app away from Recents, or Android ending the process in the background, lost unsaved ink. Now it's written to a private file:

- `MainActivity.onStop` calls `PadViewModel.persist()`. `onStop` runs whenever the app leaves the screen, which always happens before it can be swiped away or killed in the background.
- `persist()` copies the strokes on the main thread and hands the copy to `PageStore.save`, which writes on a coroutine scope owned by `ScribblePadApp`. The `ViewModel`'s own scope would be cancelled when the activity finishes, possibly mid-write.
- Writes go through `Dispatchers.IO.limitedParallelism(1)`, so they run one at a time in the order they were requested. Each write goes to `page.bin.tmp`, is synced to disk, and is renamed over `page.bin`, so a crash mid-write leaves the previous page intact.
- The file is in `noBackupFilesDir`, so the scratch page isn't included in device backups.
- At start, `PadViewModel` loads the file on that same writer and inserts the strokes beneath anything drawn in the meantime. Until the load has finished, `persist()` does nothing, so a quick stop can't overwrite the stored page with an empty one.

`StrokeCodec` is a small binary format: the magic number `SPAD`, a version, the stroke count, and for each stroke its point count followed by `x`, `y` floats. A dense page of tens of thousands of points is a few hundred kilobytes, which is why it's a file and not the saved-state bundle. A file that doesn't decode, from a future version or a damaged disk, loads as an empty page.

On Android 12 and newer, Back on a root launcher activity moves the app to the background instead of finishing it. Either way, the page is kept.

## Touch input

The canvas uses `pointerInput` with `awaitEachGesture`:

1. `awaitFirstDown` starts a stroke as soon as anything touches the paper. There's no touch slop, so a tap leaves a dot.
2. Every following event for that same pointer adds its historical (batched) positions and then its current position, so fast strokes keep their shape even though the screen samples touches faster than it draws frames.
3. The stroke ends when the pointer lifts. When Android cancels a touch, for example through its own palm detection, Compose reports it as a lift, so the stroke simply ends.

Only the pointer that started the gesture draws, and other fingers are ignored until every pointer has lifted. Fingers, styluses, and mice all draw, because many phone styluses, passive ones included, report themselves as fingers. That's also why there's no palm rejection: without a pen that identifies itself as a stylus, a palm and a pen look the same to the app.

## Drawing

On every frame the canvas fills itself with white, then strokes each stroke as a `Path` in black, 3 dp wide, with round caps and joins. Each path starts with `moveTo` on the first point, followed by `lineTo` on every point, the first one included. That zero-length first segment is what makes a single tap visible, because a round cap on a zero-length line draws a dot.

Paths are rebuilt from the points on each frame. This keeps the code short and is fast enough for handwritten pages. If pages ever get dense enough to slow down, caching the paths of finished strokes or moving to the Jetpack Ink library would be the next step.

The canvas is clipped to its bounds, so a stroke that wanders off the paper doesn't draw over the toolbar.

## Saving

1. **Decide on location, once.** `Settings.location` is `null` until the user has been asked. The first Save or Save to… with ink on the page requests `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` and records the answer, then carries on with the save. The Location button changes the setting later; turning it on requests the permission again if it's missing. The button shows location as on only while the setting is on and a permission is granted, re-checked each time the app resumes, so a permission revoked in system settings shows as off.
2. **Find the folder.** Save uses the remembered folder, described in the next section. If there isn't one, it opens the system folder picker (`ActivityResultContracts.OpenDocumentTree`), and the picker's result runs the save. Save to… always opens the picker.
3. **Take the time and capture the page.** The save time is taken once, as a `ZonedDateTime` truncated to whole seconds, and used for both the file name and the metadata. The canvas records its drawing into a `GraphicsLayer` on every frame and draws that layer to the screen, which is the approach in Google's "composable to bitmap" guidance. Saving calls `toImageBitmap()` on the layer, which renders it into a bitmap exactly the size of the paper. The white fill drawn first makes the PNG opaque. The page is captured before waiting for location, so writing during that wait doesn't change what's saved.
4. **Get a location**, if location is on. See below.
5. **Write the file.** On `Dispatchers.IO`, `PngExporter` compresses the bitmap to PNG in memory, has `PngMetadata` add the metadata chunks, creates a document named `scribble-pad-yyyy-MM-dd-HH-mm-ss.png` with MIME type `image/png` through `DocumentsContract.createDocument`, and writes the bytes into it. If the write fails, it deletes the half-written document. If two saves land in the same second, the documents provider picks a unique name; local storage appends ` (1)`.

A blank page is skipped, and Save and Save to… are disabled while a save is running. The result is shown as a toast, which also says when a save that should have had a location didn't get one. Any failure (a deleted folder, revoked access, a full disk, a provider error, or the screen being recreated mid-save) ends in the "Couldn't save" message instead of a crash, and the page stays as it was.

### Location

`Locator` uses only the platform `LocationManager` through `LocationManagerCompat`, so there's no Google Play Services dependency and the app has no network permission. `fix()`:

1. Returns nothing without a location permission, or with location turned off in system settings.
2. Takes the newest last-known location of all enabled providers. If it's at most two minutes old, that's the answer.
3. Otherwise asks for a current location, giving it five seconds, from the first available of the fused provider (Android 12 and newer), the network provider, and GPS.
4. Falls back to the last-known location if it's at most 30 minutes old, or else returns nothing and the file is saved without location.

While location is on and the app is in the foreground, `PadScreen` calls `fix()` once on each resume and ignores the result. That keeps the system's last-known location fresh, so a save rarely has to wait. Either permission works; with only approximate location granted, the coordinates are approximate.

### Metadata

`PngMetadata.embed` checks the PNG signature and IHDR, then inserts these chunks right after IHDR and leaves Android's own chunks untouched:

- **`tIME`**: the save time in UTC. PNG defines it as the last modification time.
- **`eXIf`**: a big-endian TIFF block written by `Exif`. IFD0 holds `Software`, `DateTime`, and pointers to the Exif IFD and, with a location, the GPS IFD. The Exif IFD holds `ExifVersion` 0232, `DateTimeOriginal`, `DateTimeDigitized`, and the three `OffsetTime` tags, so the local time keeps its time zone. The GPS IFD holds `GPSVersionID` 2.3, latitude and longitude as degrees, minutes, and seconds to 1/10000 s with their N/S and E/W references, altitude in centimeters with its above/below reference, `GPSHPositioningError` from the fix's accuracy, `GPSMapDatum` WGS-84, and `GPSDateStamp` and `GPSTimeStamp` from the fix's own UTC time. PNG requires `eXIf` before the image data, and its content starts straight with the `MM` byte-order mark, without JPEG's `Exif` header.
- **`iTXt` `XML:com.adobe.xmp`**: an uncompressed UTF-8 XMP packet from `Xmp` with ISO 8601 dates including the offset (`xmp:CreateDate`, `xmp:ModifyDate`, `xmp:MetadataDate`, `photoshop:DateCreated`, `exif:DateTimeOriginal`), `xmp:CreatorTool`, and the GPS values in XMP's `DDD,MM.mmmmmmK` form.
- **`tEXt` `Creation Time`** in the RFC 1123 form the PNG specification suggests, and **`tEXt` `Software`**.

The software string is `Scribble Pad` and the app's version name. The same values go into EXIF and XMP so every common tool reports the same date and place. Coordinates are rounded once from a single integer count, so seconds never come out as 60.

## Remembering the folder

The folder is the app's single persisted URI permission. When you pick a folder, the app releases any permission it persisted before and takes a persistable write permission on the new folder, so `contentResolver.persistedUriPermissions.firstOrNull()` always returns the current folder. Write access alone is enough for `createDocument`, `openOutputStream` and `deleteDocument`. Persisted permissions survive restarts and app updates and go away when the app is uninstalled or its storage is cleared.

The Storage Access Framework was chosen over `MediaStore` or file paths because it needs no permissions on any Android version, works with whatever folder the user picks, and leaves the files in the user's folder, independent of the app.

The location choice is the only other setting. It's in a small `SharedPreferences` file, exposed as a `StateFlow`.

## Window and theme

`MainActivity` calls `WindowCompat.enableEdgeToEdge` from androidx.core. Android 15 and newer already draw apps that target API 35 or higher edge to edge, and the call gives Android 8 through 14 the same layout. It's the core library's replacement for Activity's own `enableEdgeToEdge`, which is deprecated as of Activity 1.14. The system bar icons are then forced dark, because the paper stays white even when the phone uses dark theme.

The whole screen is painted white, and `safeDrawingPadding` keeps the toolbar and paper clear of the status bar, navigation bar, and camera cutouts. The toolbar is a `FlowRow`, so on a very narrow window its buttons wrap onto a second line instead of being cut off.

The manifest uses the platform's `Theme.Material.Light.NoActionBar`. It only affects the window before Compose draws its first frame, so the app needs no `themes.xml` and no AppCompat. Inside Compose, a Material 3 theme with black as the primary color makes the toolbar text black.

Nothing locks orientation or size, so the app works in portrait, landscape, split screen, and desktop windows, which Android 16 and 17 enforce on large screens anyway. Predictive back is on by default for apps targeting Android 16 and newer, and the app has no custom back handling.

## Tests

`./gradlew testDebugUnitTest` runs everything on the JVM, no device needed:

- `PngMetadataTest` builds a tiny PNG, embeds metadata, and parses it back: chunk order and CRCs, the UTC `tIME`, the `tEXt` values, every EXIF and GPS tag through a small TIFF reader, both hemispheres and negative altitude, rounding at 59.99995 seconds, the XMP values, and that a save without location has no GPS anywhere.
- `PageStoreTest` covers the page format's round trip and rejection of foreign or truncated files, and that the store writes, replaces, and reloads a page and treats a damaged file as an empty page.
- `PadTest` is a Compose UI test run by Robolectric. It draws strokes with injected swipes, checks Undo and Clear, the Location toggle's state description, and that the save buttons call back and lock while saving.

## Build

- **One module.** `settings.gradle.kts` declares the repositories and includes `:app`. There's no root `build.gradle.kts`; the app module applies its plugins directly.
- **Version catalog.** Every plugin and library version is in `gradle/libs.versions.toml`, and the Gradle version is in `gradle/wrapper/gradle-wrapper.properties`. The wrapper scripts and jar are committed so CI and terminals build the same way Android Studio does.
- **Configuration cache and build cache** are on in `gradle.properties`. Everything read from the environment goes through `providers.environmentVariable`, which the configuration cache tracks.
- **Built-in Kotlin and the new DSL.** Android Gradle Plugin 9 compiles Kotlin itself, so the `org.jetbrains.kotlin.android` plugin isn't applied, and neither `android.builtInKotlin` nor `android.newDsl` is set, as AGP 10 removes both opt-outs. The Compose compiler plugin shares the `kotlin` version and also brings that Kotlin version into the build in place of the older one AGP depends on. There's no annotation processing, so no kapt or KSP.
- **SDK levels** use AGP's `release(n)` syntax for `compileSdk`, `minSdk`, and `targetSdk`. `compileSdk` is the 37.1 minor release (`minorApiLevel = 1`), because Compose 1.13's AAR metadata requires it; `targetSdk` stays at 37, since minor releases add APIs without changing runtime behavior. `minSdk` 26 (Android 8.0) provides `java.time` and adaptive icons without desugaring or extra resources.
- **Versions from CI.** `androidComponents { onVariants { … } }` sets each output's `versionCode` and `versionName` from the `VERSION_CODE` and `VERSION_NAME` environment variables, falling back to 1 and `dev`. This is the variant API AGP 10 keeps; the legacy `applicationVariants` isn't used.
- **Signing.** When `KEYSTORE_FILE` is set, a `release` signing config is created from it and `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD`. Otherwise the release build uses the debug key.
- **Release build.** R8 shrinks and optimizes the app with the default `proguard-android-optimize.txt` rules, in full mode, which is AGP's default, and unused resources are removed. The libraries ship their own keep rules, so the app has none of its own. The dependency metadata block, which only Google Play can read, is left out of the APK.
- **Java and Kotlin bytecode targets** are left at AGP's defaults.
- **Dependencies** are five libraries plus the Compose BOM, which pins every Compose artifact to a tested set:
  - `androidx.compose.material3:material3` brings Compose UI, foundation, and runtime with it.
  - `androidx.activity:activity-compose` provides `setContent`, `rememberLauncherForActivityResult`, and `viewModels()`.
  - `androidx.core:core` provides `WindowCompat`, `ContextCompat`, and `LocationManagerCompat`.
  - `androidx.lifecycle:lifecycle-viewmodel` provides `ViewModel` and the `viewModelFactory` DSL.
  - `androidx.lifecycle:lifecycle-runtime-compose` provides `collectAsStateWithLifecycle` and `LocalLifecycleOwner`.
  - Tests add JUnit 4, Robolectric, and Compose's `ui-test-junit4`, with `ui-test-manifest` in debug builds for the test activity.

## Ideas for later

- Lower-latency ink with Jetpack Ink (`androidx.ink`), or front-buffered rendering with motion prediction.
- Palm rejection for pens that identify as styluses: once a stylus pointer appears, ignore finger touches.
- Pressure-sensitive line width.
- Making Clear undoable.
- Also persisting the page shortly after each stroke, so a crash loses less.
