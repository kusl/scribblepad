# Architecture

Scribble Pad is one activity with one Compose screen. There's no navigation, database, settings screen, or dependency injection, and all of the app's behavior is in two Kotlin files.

## Project layout

| Path | Contents |
| --- | --- |
| `app/src/main/java/com/example/scribblepad/MainActivity.kt` | `MainActivity`, which sets up the window, and `PadViewModel`, which holds the page. |
| `app/src/main/java/com/example/scribblepad/Pad.kt` | The `Pad` composable: toolbar, paper, touch handling, and saving. |
| `app/src/main/AndroidManifest.xml` | The launcher activity, app name, icon, and theme. No permissions. |
| `app/src/main/res/mipmap-anydpi/ic_launcher.xml` | Adaptive launcher icon, including the monochrome layer used for themed icons. |
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | The squiggle drawn on the icon. |
| `settings.gradle.kts`, `app/build.gradle.kts`, `gradle/` | Build setup, described at the end of this document. |

## The page

`PadViewModel.strokes` is the whole document: a `SnapshotStateList` of strokes, where each stroke is a `SnapshotStateList<Offset>` of points in pixels, measured from the top-left corner of the paper. Points are appended while the pen moves.

Both levels are Compose snapshot state and are read only inside the canvas's draw block, so adding a point invalidates just the drawing of the canvas. Nothing recomposes while you write.

The list lives in a `ViewModel`, so it survives everything that recreates the activity: rotation, folding and unfolding, window resizing, and switching between light and dark theme. It isn't written to disk or to saved instance state. A dense page holds tens of thousands of points, which is too much for the saved-state bundle, and a storage layer would add more code than the feature is worth here. The trade-off is that a process kill loses unsaved strokes.

On Android 12 and newer, Back on a root launcher activity moves the app to the background instead of finishing it, so Back doesn't clear the page either.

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

A save has three steps.

1. **Find the folder.** Save uses the remembered folder, described in the next section. If there isn't one, it opens the system folder picker (`ActivityResultContracts.OpenDocumentTree`), and the picker's result runs the save. Save to… always opens the picker.
2. **Capture the page.** The canvas records its drawing into a `GraphicsLayer` on every frame and draws that layer to the screen, which is the approach in Google's "composable to bitmap" guidance. Saving calls `toImageBitmap()` on the layer, which renders it into a bitmap exactly the size of the paper. The white fill drawn first makes the PNG opaque.
3. **Write the file.** On `Dispatchers.IO`, the app creates a document named `scribble-pad-yyyy-MM-dd-HH-mm-ss.png` with MIME type `image/png` in the folder through `DocumentsContract.createDocument`, then compresses the bitmap as PNG straight into it. The time is the phone's local time. If two saves land in the same second, the documents provider picks a unique name; local storage appends ` (1)`.

A blank page is skipped, and the result of a save is shown as a toast. The capture and the write run inside one `runCatching`, so any failure (a deleted folder, revoked access, a full disk, a provider error, or the screen being recreated mid-save) ends in the "Couldn't save" message instead of a crash, and the page stays as it was.

## Remembering the folder

There's no preferences file. The folder is the app's single persisted URI permission. When you pick a folder, the app releases any permission it persisted before and takes a persistable write permission on the new folder, so `contentResolver.persistedUriPermissions.firstOrNull()` always returns the current folder. Write access alone is enough for `createDocument` and `openOutputStream`. Persisted permissions survive restarts and app updates and go away when the app is uninstalled or its storage is cleared.

The Storage Access Framework was chosen over `MediaStore` or file paths because it needs no permissions on any Android version, works with whatever folder the user picks, and leaves the files in the user's folder, independent of the app.

## Window and theme

`MainActivity` calls `WindowCompat.enableEdgeToEdge` from androidx.core. Android 15 and newer already draw apps that target API 35 or higher edge to edge, and the call gives Android 8 through 14 the same layout. It's the core library's replacement for Activity's own `enableEdgeToEdge`, which is deprecated as of Activity 1.14. The system bar icons are then forced dark, because the paper stays white even when the phone uses dark theme.

The whole screen is painted white, and `safeDrawingPadding` keeps the toolbar and paper clear of the status bar, navigation bar, and camera cutouts.

The manifest uses the platform's `Theme.Material.Light.NoActionBar`. It only affects the window before Compose draws its first frame, so the app needs no `themes.xml` and no AppCompat. Inside Compose, a Material 3 theme with black as the primary color makes the toolbar text black.

Nothing locks orientation or size, so the app works in portrait, landscape, split screen, and desktop windows, which Android 16 and 17 enforce on large screens anyway. Predictive back is on by default for apps targeting Android 16 and newer, and the app has no custom back handling.

## Build

- **One module.** `settings.gradle.kts` declares the repositories and includes `:app`. There's no root `build.gradle.kts`; the app module applies its plugins directly.
- **Version catalog.** Every plugin and library version is in `gradle/libs.versions.toml`, and the Gradle version is in `gradle/wrapper/gradle-wrapper.properties`.
- **Built-in Kotlin.** Android Gradle Plugin 9 compiles Kotlin itself, so the `org.jetbrains.kotlin.android` plugin isn't applied; AGP 9 rejects it. The Compose compiler plugin shares the `kotlin` version and also brings that Kotlin version into the build in place of the older one AGP depends on.
- **SDK levels** use AGP's `release(n)` syntax for `compileSdk`, `minSdk`, and `targetSdk`. `minSdk` 26 (Android 8.0) provides `java.time` and adaptive icons without desugaring or extra resources.
- **Java and Kotlin bytecode targets** are left at AGP's defaults.
- **Dependencies** are three libraries plus the Compose BOM, which pins every Compose artifact to a tested set:
  - `androidx.compose.material3:material3` brings Compose UI, foundation, and runtime with it.
  - `androidx.activity:activity-compose` provides `setContent`, `rememberLauncherForActivityResult`, and `viewModels()`, and brings Lifecycle's `ViewModel`.
  - `androidx.core:core` provides `WindowCompat`.
- **Release build.** R8 shrinks and optimizes the app with the default `proguard-android-optimize.txt` rules. The libraries ship their own keep rules, so the app has none of its own. The build is signed with the debug key for easy installation on your own devices.
- **Gradle wrapper.** Only `gradle-wrapper.properties` is included. Android Studio reads it directly, and the README explains how to generate the scripts for terminal builds.

## Ideas for later

- Lower-latency ink with Jetpack Ink (`androidx.ink`), or front-buffered rendering with motion prediction.
- Palm rejection for pens that identify as styluses: once a stylus pointer appears, ignore finger touches.
- Pressure-sensitive line width.
- Keeping the page across process death by writing strokes to a file.
- Making Clear undoable.
