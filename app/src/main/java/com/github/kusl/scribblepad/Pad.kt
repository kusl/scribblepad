package com.github.kusl.scribblepad

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

const val PAPER_TAG = "paper"
const val LOCATION_TAG = "location"

/** Wires the page to saving, the folder picker, and location. */
@Composable
fun PadScreen(pad: PadViewModel) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val locator = remember { Locator(context.applicationContext) }
    val exporter = remember { PngExporter(resolver) }
    val software = remember { "Scribble Pad ${context.versionName()}" }
    val location by pad.location.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    // Re-checked on every resume, in case the permission was changed in system settings.
    val permitted = remember(lifecycle) { locator.hasPermission() }
    val locationOn = location == true && permitted
    var saving by remember { mutableStateOf(false) }
    var pendingSave by rememberSaveable { mutableStateOf<Boolean?>(null) } // true: pick a folder first

    fun toast(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    LaunchedEffect(locationOn, lifecycle.isAtLeast(Lifecycle.State.RESUMED)) {
        // Warms the system's location cache so a save rarely waits for a fix.
        if (locationOn && lifecycle.isAtLeast(Lifecycle.State.RESUMED)) locator.fix()
    }

    fun save(folder: Uri) {
        if (pad.strokes.isEmpty() || saving) return
        saving = true
        scope.launch {
            val created = ZonedDateTime.now().truncatedTo(ChronoUnit.SECONDS)
            val message = try {
                val bitmap = layer.toImageBitmap().asAndroidBitmap()
                val tagLocation = pad.location.value == true
                val fix = if (tagLocation) locator.fix() else null
                val name = exporter.save(bitmap, folder, ScribbleMetadata(created, software, fix))
                if (tagLocation && fix == null) "Saved $name without location" else "Saved $name"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't save. Try Save to…"
            } finally {
                saving = false
            }
            toast(message)
        }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) {
            resolver.persistedUriPermissions.forEach {
                resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            resolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            save(folder)
        }
    }

    fun saveTo(pick: Boolean) {
        val folder = if (pick) null else resolver.persistedUriPermissions.firstOrNull()?.uri
        if (folder == null) pickFolder.launch(null) else save(folder)
    }

    val requestLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val granted = grants.values.any { it }
        pad.setLocation(granted)
        val pick = pendingSave
        pendingSave = null
        if (pick != null) {
            saveTo(pick)
        } else if (!granted) {
            toast("Allow location for Scribble Pad in system settings to tag saves")
        }
    }

    // The first save with ink on the page asks once whether to record location.
    fun startSave(pick: Boolean) {
        if (location == null && pad.strokes.isNotEmpty()) {
            pendingSave = pick
            requestLocation.launch(LOCATION_PERMISSIONS)
        } else {
            saveTo(pick)
        }
    }

    Pad(
        strokes = pad.strokes,
        layer = layer,
        locationOn = locationOn,
        saving = saving,
        onUndo = pad::undo,
        onClear = pad::clear,
        onToggleLocation = {
            when {
                locationOn -> pad.setLocation(false)
                locator.hasPermission() -> pad.setLocation(true)
                else -> requestLocation.launch(LOCATION_PERMISSIONS)
            }
        },
        onSaveTo = { startSave(pick = true) },
        onSave = { startSave(pick = false) },
    )
}

/** Toolbar and paper. Stateless apart from the touch handling that appends to [strokes]. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Pad(
    strokes: SnapshotStateList<List<Offset>>,
    layer: GraphicsLayer,
    locationOn: Boolean,
    saving: Boolean,
    onUndo: () -> Unit,
    onClear: () -> Unit,
    onToggleLocation: () -> Unit,
    onSaveTo: () -> Unit,
    onSave: () -> Unit,
) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Color.Black)) {
        Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onUndo) { Text("Undo") }
                TextButton(onClick = onClear) { Text("Clear") }
                TextButton(
                    onClick = onToggleLocation,
                    modifier = Modifier.testTag(LOCATION_TAG).semantics {
                        role = Role.Switch
                        stateDescription = if (locationOn) "On" else "Off"
                    },
                ) {
                    Text(
                        if (locationOn) "✓ Location" else "Location",
                        color = if (locationOn) Color.Black else Color.Gray,
                    )
                }
                TextButton(onClick = onSaveTo, enabled = !saving) { Text("Save to…") }
                TextButton(onClick = onSave, enabled = !saving) { Text(if (saving) "Saving…" else "Save") }
            }
            HorizontalDivider()
            Canvas(
                Modifier
                    .fillMaxSize()
                    .testTag(PAPER_TAG)
                    .clipToBounds()
                    .drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    }
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val stroke = mutableStateListOf(down.position)
                            strokes += stroke
                            do {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.historical.forEach { stroke += it.position }
                                stroke += change.position
                            } while (change.pressed)
                        }
                    },
            ) {
                drawRect(Color.White)
                val ink = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                strokes.forEach { points ->
                    val path = Path().apply {
                        moveTo(points[0].x, points[0].y)
                        points.forEach { lineTo(it.x, it.y) }
                    }
                    drawPath(path, Color.Black, style = ink)
                }
            }
        }
    }
}
