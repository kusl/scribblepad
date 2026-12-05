package com.github.kusl.scribblepad

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.zip.CRC32

/**
 * Adds date, time and location to a PNG in the places readers look for them:
 * `tIME` (modification time, UTC), `eXIf` (EXIF dates, offsets and GPS),
 * an XMP packet in `iTXt`, and `tEXt` "Creation Time" and "Software".
 */
object PngMetadata {
    private val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

    // Signature, then IHDR: length, type, 13 data bytes, CRC.
    private const val IHDR_END = 8 + 4 + 4 + 13 + 4

    fun embed(png: ByteArray, meta: ScribbleMetadata): ByteArray {
        require(
            png.size > IHDR_END &&
                png.copyOf(signature.size).contentEquals(signature) &&
                String(png, 12, 4, Charsets.US_ASCII) == "IHDR",
        ) { "Not a PNG" }

        val out = ByteArrayOutputStream(png.size + 4096)
        out.write(png, 0, IHDR_END)
        // eXIf must come before IDAT; the others may go anywhere, so all sit right after IHDR.
        out.chunk("tIME", time(meta))
        out.chunk("eXIf", Exif.encode(meta))
        out.chunk("iTXt", internationalText("XML:com.adobe.xmp", Xmp.encode(meta)))
        out.chunk("tEXt", text("Creation Time", DateTimeFormatter.RFC_1123_DATE_TIME.format(meta.created)))
        out.chunk("tEXt", text("Software", meta.software))
        out.write(png, IHDR_END, png.size - IHDR_END)
        return out.toByteArray()
    }

    private fun time(meta: ScribbleMetadata): ByteArray {
        val utc = meta.created.withZoneSameInstant(ZoneOffset.UTC)
        return ByteBuffer.allocate(7)
            .putShort(utc.year.toShort())
            .put(utc.monthValue.toByte())
            .put(utc.dayOfMonth.toByte())
            .put(utc.hour.toByte())
            .put(utc.minute.toByte())
            .put(utc.second.toByte())
            .array()
    }

    private fun text(keyword: String, value: String): ByteArray =
        keyword.toByteArray(Charsets.ISO_8859_1) + 0 + value.toByteArray(Charsets.ISO_8859_1)

    // Keyword, NUL, uncompressed (0, 0), empty language tag and translated keyword, UTF-8 text.
    private fun internationalText(keyword: String, value: String): ByteArray =
        keyword.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 0, 0, 0, 0) + value.toByteArray(Charsets.UTF_8)

    private fun ByteArrayOutputStream.chunk(type: String, data: ByteArray) {
        val typeBytes = type.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply { update(typeBytes); update(data) }
        write(ByteBuffer.allocate(4).putInt(data.size).array())
        write(typeBytes)
        write(data)
        write(ByteBuffer.allocate(4).putInt(crc.value.toInt()).array())
    }
}
