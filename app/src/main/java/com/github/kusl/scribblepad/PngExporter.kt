package com.github.kusl.scribblepad

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/** Writes a page as a PNG with metadata into a folder picked through the Storage Access Framework. */
class PngExporter(private val resolver: ContentResolver) {
    /** Returns the file name. Throws on any failure, after removing a half-written file. */
    suspend fun save(bitmap: Bitmap, folder: Uri, meta: ScribbleMetadata): String = withContext(Dispatchers.IO) {
        val name = fileName(meta.created)
        val png = ByteArrayOutputStream().also { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }.toByteArray()
        val bytes = PngMetadata.embed(png, meta)
        val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        val file = checkNotNull(DocumentsContract.createDocument(resolver, parent, "image/png", name))
        try {
            checkNotNull(resolver.openOutputStream(file)).use { it.write(bytes) }
        } catch (e: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, file) }
            throw e
        }
        name
    }
}
