package com.github.kusl.scribblepad

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** Keeps the unsaved page in a private file so it survives the app being closed or killed. */
class PageStore(private val file: File, private val scope: CoroutineScope) {
    // One writer at a time, in the order saves were requested.
    private val io = Dispatchers.IO.limitedParallelism(1)

    suspend fun load(): List<List<Offset>> = withContext(io) {
        if (!file.exists()) emptyList() else runCatching { StrokeCodec.decode(file.readBytes()) }.getOrDefault(emptyList())
    }

    fun save(strokes: List<List<Offset>>): Job = scope.launch(io) {
        val temp = File(file.path + ".tmp")
        runCatching {
            FileOutputStream(temp).use {
                it.write(StrokeCodec.encode(strokes))
                it.fd.sync()
            }
            if (!temp.renameTo(file)) throw IOException("rename failed")
        }.onFailure { temp.delete() }
    }
}

/** Binary page format: magic, version, then each stroke as a point count followed by x, y floats. */
object StrokeCodec {
    private const val MAGIC = 0x53504144 // "SPAD"
    private const val VERSION = 1

    fun encode(page: List<List<Offset>>): ByteArray {
        val strokes = page.filter { it.isNotEmpty() }
        val bytes = ByteArrayOutputStream(16 + strokes.sumOf { 4 + 8 * it.size })
        DataOutputStream(bytes).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(strokes.size)
            strokes.forEach { stroke ->
                out.writeInt(stroke.size)
                stroke.forEach {
                    out.writeFloat(it.x)
                    out.writeFloat(it.y)
                }
            }
        }
        return bytes.toByteArray()
    }

    fun decode(bytes: ByteArray): List<List<Offset>> = DataInputStream(bytes.inputStream()).use { input ->
        require(input.readInt() == MAGIC && input.readInt() == VERSION) { "Unknown page format" }
        val strokeCount = input.readInt()
        require(strokeCount >= 0)
        List(strokeCount) {
            val pointCount = input.readInt()
            require(pointCount in 1..(bytes.size / 8)) { "Bad stroke" }
            List(pointCount) { Offset(input.readFloat(), input.readFloat()) }
        }.also { require(input.read() == -1) { "Trailing data" } }
    }
}
