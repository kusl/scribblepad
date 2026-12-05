package com.github.kusl.scribblepad

import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PageStoreTest {
    private val page = listOf(
        listOf(Offset(1f, 2f)),
        listOf(Offset(0f, 0f), Offset(10.5f, -3.25f), Offset(1e6f, 7f)),
    )

    @Test
    fun codecRoundTrips() {
        assertEquals(page, StrokeCodec.decode(StrokeCodec.encode(page)))
        assertEquals(emptyList<List<Offset>>(), StrokeCodec.decode(StrokeCodec.encode(emptyList())))
    }

    @Test
    fun codecDropsEmptyStrokes() {
        assertEquals(page, StrokeCodec.decode(StrokeCodec.encode(page + listOf(emptyList()))))
    }

    @Test(expected = IllegalArgumentException::class)
    fun codecRejectsOtherFiles() {
        StrokeCodec.decode("not a page at all".toByteArray())
    }

    @Test(expected = Exception::class)
    fun codecRejectsTruncatedFiles() {
        val bytes = StrokeCodec.encode(page)
        StrokeCodec.decode(bytes.copyOf(bytes.size - 3))
    }

    @Test
    fun storeSavesAndLoads() = runBlocking {
        val dir = Files.createTempDirectory("page").toFile()
        val store = PageStore(File(dir, "page.bin"), CoroutineScope(Dispatchers.Default))
        assertEquals(emptyList<List<Offset>>(), store.load())
        store.save(page).join()
        store.save(page.take(1)).join()
        assertEquals(page.take(1), PageStore(File(dir, "page.bin"), this).load())
        assertFalse(File(dir, "page.bin.tmp").exists())
        dir.deleteRecursively()
        Unit
    }

    @Test
    fun corruptFileLoadsAsEmptyPage() = runBlocking {
        val file = File.createTempFile("page", ".bin").apply { writeText("garbage") }
        assertTrue(PageStore(file, this).load().isEmpty())
        file.delete()
        Unit
    }
}
