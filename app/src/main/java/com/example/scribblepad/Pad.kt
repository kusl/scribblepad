package com.example.scribblepad

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private val timestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss")

@Composable
fun Pad(strokes: SnapshotStateList<List<Offset>>) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()

    suspend fun save(folder: Uri) {
        if (strokes.isEmpty()) return
        val name = "scribble-pad-${LocalDateTime.now().format(timestamp)}.png"
        val message = runCatching {
            val bitmap = layer.toImageBitmap().asAndroidBitmap()
            withContext(Dispatchers.IO) {
                val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                val file = DocumentsContract.createDocument(resolver, parent, "image/png", name)!!
                resolver.openOutputStream(file)!!.use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            }
            "Saved $name"
        }.getOrDefault("Couldn't save. Try Save to…")
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) {
            resolver.persistedUriPermissions.forEach {
                resolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            resolver.takePersistableUriPermission(folder, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            scope.launch { save(folder) }
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(primary = Color.Black)) {
        Column(Modifier.fillMaxSize().background(Color.White).safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = { strokes.removeLastOrNull() }) { Text("Undo") }
                TextButton(onClick = { strokes.clear() }) { Text("Clear") }
                TextButton(onClick = { pickFolder.launch(null) }) { Text("Save to…") }
                TextButton(onClick = {
                    val folder = resolver.persistedUriPermissions.firstOrNull()?.uri
                    if (folder == null) pickFolder.launch(null) else scope.launch { save(folder) }
                }) { Text("Save") }
            }
            HorizontalDivider()
            Canvas(
                Modifier
                    .fillMaxSize()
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
