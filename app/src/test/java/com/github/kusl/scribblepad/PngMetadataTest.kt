package com.github.kusl.scribblepad

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.zip.CRC32
import java.util.zip.Deflater

class PngMetadataTest {
    private val created = ZonedDateTime.of(2026, 10, 1, 14, 30, 5, 0, ZoneId.of("America/New_York"))
    private val fix = GeoFix(
        latitude = 40.446195,
        longitude = -79.948862,
        altitude = 312.456,
        accuracy = 4.5,
        time = Instant.parse("2026-10-01T18:29:58.250Z"),
    )
    private val withLocation = ScribbleMetadata(created, "Scribble Pad 2026.10.01.7", fix)
    private val withoutLocation = withLocation.copy(location = null)

    @Test
    fun fileNameUsesLocalTime() {
        assertEquals("scribble-pad-2026-10-01-14-30-05.png", fileName(created))
    }

    @Test
    fun keepsOriginalChunksAndAddsValidOnesAfterHeader() {
        val original = tinyPng()
        val chunks = chunks(PngMetadata.embed(original, withLocation))
        assertEquals(listOf("IHDR", "tIME", "eXIf", "iTXt", "tEXt", "tEXt", "IDAT", "IEND"), chunks.map { it.first })
        assertEquals(chunks(original).map { it.first to it.second.toList() }, chunks.filter { it.first in setOf("IHDR", "IDAT", "IEND") }.map { it.first to it.second.toList() })
    }

    @Test
    fun timeChunkIsUtc() {
        val time = chunk(PngMetadata.embed(tinyPng(), withLocation), "tIME")
        val buffer = ByteBuffer.wrap(time)
        assertEquals(2026, buffer.short.toInt())
        assertArrayEquals(byteArrayOf(10, 1, 18, 30, 5), ByteArray(5).also { buffer.get(it) })
    }

    @Test
    fun textChunksHoldCreationTimeAndSoftware() {
        val texts = chunks(PngMetadata.embed(tinyPng(), withLocation)).filter { it.first == "tEXt" }
            .map { String(it.second, Charsets.ISO_8859_1).split('\u0000') }
        assertEquals(listOf("Creation Time", "Thu, 1 Oct 2026 14:30:05 -0400"), texts[0])
        assertEquals(listOf("Software", "Scribble Pad 2026.10.01.7"), texts[1])
    }

    @Test
    fun exifHasLocalDateTimeOffsetAndGps() {
        val tiff = Tiff(chunk(PngMetadata.embed(tinyPng(), withLocation), "eXIf"))
        val ifd0 = tiff.ifd(8)
        assertEquals("Scribble Pad 2026.10.01.7", tiff.ascii(ifd0.getValue(Exif.TAG_SOFTWARE)))
        assertEquals("2026:10:01 14:30:05", tiff.ascii(ifd0.getValue(Exif.TAG_DATE_TIME)))

        val exif = tiff.ifd(tiff.long(ifd0.getValue(Exif.TAG_EXIF_IFD)))
        assertEquals("0232", String(exif.getValue(Exif.TAG_EXIF_VERSION).raw, Charsets.US_ASCII))
        assertEquals("2026:10:01 14:30:05", tiff.ascii(exif.getValue(Exif.TAG_DATE_TIME_ORIGINAL)))
        assertEquals("2026:10:01 14:30:05", tiff.ascii(exif.getValue(Exif.TAG_DATE_TIME_DIGITIZED)))
        assertEquals("-04:00", tiff.ascii(exif.getValue(Exif.TAG_OFFSET_TIME_ORIGINAL)))

        val gps = tiff.ifd(tiff.long(ifd0.getValue(Exif.TAG_GPS_IFD)))
        assertArrayEquals(byteArrayOf(2, 3, 0, 0), gps.getValue(Exif.TAG_GPS_VERSION).raw)
        assertEquals("N", tiff.ascii(gps.getValue(Exif.TAG_GPS_LATITUDE_REF)))
        assertEquals("W", tiff.ascii(gps.getValue(Exif.TAG_GPS_LONGITUDE_REF)))
        assertEquals(40.446195, tiff.degrees(gps.getValue(Exif.TAG_GPS_LATITUDE)), 1e-6)
        assertEquals(79.948862, tiff.degrees(gps.getValue(Exif.TAG_GPS_LONGITUDE)), 1e-6)
        assertArrayEquals(byteArrayOf(0), gps.getValue(Exif.TAG_GPS_ALTITUDE_REF).raw.copyOf(1))
        assertEquals(312.46, tiff.rationals(gps.getValue(Exif.TAG_GPS_ALTITUDE)).single(), 1e-9)
        assertEquals(listOf(18.0, 29.0, 58.25), tiff.rationals(gps.getValue(Exif.TAG_GPS_TIME_STAMP)))
        assertEquals("2026:10:01", tiff.ascii(gps.getValue(Exif.TAG_GPS_DATE_STAMP)))
        assertEquals("WGS-84", tiff.ascii(gps.getValue(Exif.TAG_GPS_MAP_DATUM)))
        assertEquals(4.5, tiff.rationals(gps.getValue(Exif.TAG_GPS_H_POSITIONING_ERROR)).single(), 1e-9)
    }

    @Test
    fun noLocationMeansNoGpsAnywhere() {
        val png = PngMetadata.embed(tinyPng(), withoutLocation)
        val tiff = Tiff(chunk(png, "eXIf"))
        val ifd0 = tiff.ifd(8)
        assertNull(ifd0[Exif.TAG_GPS_IFD])
        assertTrue(Exif.TAG_EXIF_IFD in ifd0)
        assertFalse(xmp(png).contains("GPS"))
    }

    @Test
    fun southernAndEasternHemispheresAndBelowSeaLevel() {
        val tiff = Tiff(Exif.encode(withLocation.copy(location = fix.copy(latitude = -33.8688, longitude = 151.2093, altitude = -12.0))))
        val gps = tiff.ifd(tiff.long(tiff.ifd(8).getValue(Exif.TAG_GPS_IFD)))
        assertEquals("S", tiff.ascii(gps.getValue(Exif.TAG_GPS_LATITUDE_REF)))
        assertEquals("E", tiff.ascii(gps.getValue(Exif.TAG_GPS_LONGITUDE_REF)))
        assertEquals(1, gps.getValue(Exif.TAG_GPS_ALTITUDE_REF).raw[0].toInt())
        assertEquals(12.0, tiff.rationals(gps.getValue(Exif.TAG_GPS_ALTITUDE)).single(), 1e-9)
    }

    @Test
    fun degreesMinutesSecondsNeverRoundToSixtySeconds() {
        assertEquals(listOf(11L to 1L, 0L to 1L, 0L to 10_000L), Exif.degreesMinutesSeconds(10.99999999999))
        assertEquals(listOf(180L to 1L, 0L to 1L, 0L to 10_000L), Exif.degreesMinutesSeconds(-180.0))
    }

    @Test
    fun xmpHasDatesAndCoordinates() {
        val xmp = xmp(PngMetadata.embed(tinyPng(), withLocation))
        assertTrue(xmp.contains("xmp:CreateDate=\"2026-10-01T14:30:05-04:00\""))
        assertTrue(xmp.contains("exif:DateTimeOriginal=\"2026-10-01T14:30:05-04:00\""))
        assertTrue(xmp.contains("exif:GPSLatitude=\"40,26.771700N\""))
        assertTrue(xmp.contains("exif:GPSLongitude=\"79,56.931720W\""))
        assertTrue(xmp.contains("exif:GPSTimeStamp=\"2026-10-01T18:29:58.250Z\""))
        assertTrue(xmp.startsWith("<?xpacket begin=\"﻿\""))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonPng() {
        PngMetadata.embed(ByteArray(64), withLocation)
    }

    private fun xmp(png: ByteArray): String {
        val data = chunk(png, "iTXt")
        val keyword = "XML:com.adobe.xmp".toByteArray(Charsets.ISO_8859_1)
        assertArrayEquals(keyword, data.copyOf(keyword.size))
        return String(data, keyword.size + 5, data.size - keyword.size - 5, Charsets.UTF_8)
    }

    private fun chunk(png: ByteArray, type: String) = chunks(png).single { it.first == type }.second

    /** Parses every chunk and checks its CRC. */
    private fun chunks(png: ByteArray): List<Pair<String, ByteArray>> {
        val buffer = ByteBuffer.wrap(png, 8, png.size - 8)
        return buildList {
            while (buffer.hasRemaining()) {
                val data = ByteArray(buffer.int)
                val type = ByteArray(4).also { buffer.get(it) }
                buffer.get(data)
                val crc = CRC32().apply { update(type); update(data) }.value.toInt()
                assertEquals("CRC of ${String(type)}", crc, buffer.int)
                add(String(type, Charsets.US_ASCII) to data)
            }
        }
    }

    private fun tinyPng(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        fun chunk(type: String, data: ByteArray) {
            val typeBytes = type.toByteArray(Charsets.US_ASCII)
            out.write(ByteBuffer.allocate(4).putInt(data.size).array())
            out.write(typeBytes)
            out.write(data)
            out.write(ByteBuffer.allocate(4).putInt(CRC32().apply { update(typeBytes); update(data) }.value.toInt()).array())
        }
        chunk("IHDR", ByteBuffer.allocate(13).putInt(1).putInt(1).put(8).put(0).put(0).put(0).put(0).array())
        val deflater = Deflater().apply { setInput(byteArrayOf(0, -1)); finish() }
        val compressed = ByteArray(64).let { it.copyOf(deflater.deflate(it)) }
        chunk("IDAT", compressed)
        chunk("IEND", ByteArray(0))
        return out.toByteArray()
    }

    private class Field(val type: Int, val count: Int, val raw: ByteArray)

    /** Just enough of a big-endian TIFF reader to check what Exif.encode wrote. */
    private class Tiff(private val bytes: ByteArray) {
        private val buffer = ByteBuffer.wrap(bytes)

        init {
            assertEquals(0x4D4D, buffer.getShort(0).toInt())
            assertEquals(42, buffer.getShort(2).toInt())
            assertEquals(8, buffer.getInt(4))
        }

        fun ifd(offset: Int): Map<Int, Field> {
            val count = buffer.getShort(offset).toInt()
            var previous = -1
            return (0 until count).associate { i ->
                val at = offset + 2 + 12 * i
                val tag = buffer.getShort(at).toInt() and 0xFFFF
                assertTrue("tags sorted", tag > previous)
                previous = tag
                val type = buffer.getShort(at + 2).toInt()
                val n = buffer.getInt(at + 4)
                val size = n * when (type) { 1, 2, 7 -> 1; 3 -> 2; 4 -> 4; 5 -> 8; else -> error("type $type") }
                val start = if (size <= 4) at + 8 else buffer.getInt(at + 8)
                tag to Field(type, n, bytes.copyOfRange(start, start + size))
            }.also { assertEquals(0, buffer.getInt(offset + 2 + 12 * count)) }
        }

        fun ascii(field: Field): String {
            assertEquals(2, field.type)
            assertEquals(0, field.raw.last().toInt())
            return String(field.raw, 0, field.raw.size - 1, Charsets.US_ASCII)
        }

        fun long(field: Field): Int = ByteBuffer.wrap(field.raw).int

        fun rationals(field: Field): List<Double> {
            val values = ByteBuffer.wrap(field.raw)
            return List(field.count) { values.int.toDouble() / values.int }
        }

        fun degrees(field: Field) = rationals(field).let { (d, m, s) -> d + m / 60 + s / 3600 }
    }
}
