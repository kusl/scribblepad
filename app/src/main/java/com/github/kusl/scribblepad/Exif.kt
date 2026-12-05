package com.github.kusl.scribblepad

import java.nio.ByteBuffer
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Big-endian TIFF/EXIF block for a PNG `eXIf` chunk: IFD0, the Exif IFD and, with a fix, the GPS IFD. */
internal object Exif {
    private const val BYTE = 1
    private const val ASCII = 2
    private const val LONG = 4
    private const val RATIONAL = 5
    private const val UNDEFINED = 7

    const val TAG_SOFTWARE = 0x0131
    const val TAG_DATE_TIME = 0x0132
    const val TAG_EXIF_IFD = 0x8769
    const val TAG_GPS_IFD = 0x8825
    const val TAG_EXIF_VERSION = 0x9000
    const val TAG_DATE_TIME_ORIGINAL = 0x9003
    const val TAG_DATE_TIME_DIGITIZED = 0x9004
    const val TAG_OFFSET_TIME = 0x9010
    const val TAG_OFFSET_TIME_ORIGINAL = 0x9011
    const val TAG_OFFSET_TIME_DIGITIZED = 0x9012
    const val TAG_GPS_VERSION = 0x0000
    const val TAG_GPS_LATITUDE_REF = 0x0001
    const val TAG_GPS_LATITUDE = 0x0002
    const val TAG_GPS_LONGITUDE_REF = 0x0003
    const val TAG_GPS_LONGITUDE = 0x0004
    const val TAG_GPS_ALTITUDE_REF = 0x0005
    const val TAG_GPS_ALTITUDE = 0x0006
    const val TAG_GPS_TIME_STAMP = 0x0007
    const val TAG_GPS_MAP_DATUM = 0x0012
    const val TAG_GPS_DATE_STAMP = 0x001D
    const val TAG_GPS_H_POSITIONING_ERROR = 0x001F

    private val dateTime = DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", Locale.ROOT)
    private val offset = DateTimeFormatter.ofPattern("xxx", Locale.ROOT)
    private val gpsDate = DateTimeFormatter.ofPattern("yyyy:MM:dd", Locale.ROOT)

    private class Entry(val tag: Int, val type: Int, val count: Int, val value: ByteArray)

    fun encode(meta: ScribbleMetadata): ByteArray {
        val local = dateTime.format(meta.created)
        val zone = offset.format(meta.created)
        val exif = listOf(
            Entry(TAG_EXIF_VERSION, UNDEFINED, 4, "0232".toByteArray(Charsets.US_ASCII)),
            ascii(TAG_DATE_TIME_ORIGINAL, local),
            ascii(TAG_DATE_TIME_DIGITIZED, local),
            ascii(TAG_OFFSET_TIME, zone),
            ascii(TAG_OFFSET_TIME_ORIGINAL, zone),
            ascii(TAG_OFFSET_TIME_DIGITIZED, zone),
        )
        val gps = meta.location?.let(::gps)

        // Pointer entries are 4-byte LONGs stored inline, so IFD sizes don't depend on their values.
        val ifd0Size = size(listOf(ascii(TAG_SOFTWARE, meta.software), ascii(TAG_DATE_TIME, local))) +
            12 * (if (gps == null) 1 else 2)
        val exifOffset = 8 + ifd0Size
        val gpsOffset = exifOffset + size(exif)
        val ifd0 = buildList {
            add(ascii(TAG_SOFTWARE, meta.software))
            add(ascii(TAG_DATE_TIME, local))
            add(long(TAG_EXIF_IFD, exifOffset))
            if (gps != null) add(long(TAG_GPS_IFD, gpsOffset))
        }

        val out = ByteBuffer.allocate(gpsOffset + (gps?.let(::size) ?: 0))
        out.put(0x4D).put(0x4D).putShort(42).putInt(8)
        out.writeIfd(ifd0)
        out.writeIfd(exif)
        gps?.let { out.writeIfd(it) }
        check(!out.hasRemaining())
        return out.array()
    }

    private fun gps(fix: GeoFix): List<Entry> {
        val utc = fix.time.atOffset(ZoneOffset.UTC)
        return buildList {
            add(Entry(TAG_GPS_VERSION, BYTE, 4, byteArrayOf(2, 3, 0, 0)))
            add(ascii(TAG_GPS_LATITUDE_REF, if (fix.latitude >= 0) "N" else "S"))
            add(rational(TAG_GPS_LATITUDE, degreesMinutesSeconds(fix.latitude)))
            add(ascii(TAG_GPS_LONGITUDE_REF, if (fix.longitude >= 0) "E" else "W"))
            add(rational(TAG_GPS_LONGITUDE, degreesMinutesSeconds(fix.longitude)))
            fix.altitude?.let {
                add(Entry(TAG_GPS_ALTITUDE_REF, BYTE, 1, byteArrayOf(if (it < 0) 1 else 0)))
                add(rational(TAG_GPS_ALTITUDE, listOf((abs(it) * 100).roundToLong() to 100L)))
            }
            add(
                rational(
                    TAG_GPS_TIME_STAMP,
                    listOf(
                        utc.hour.toLong() to 1L,
                        utc.minute.toLong() to 1L,
                        utc.second * 1000L + utc.nano / 1_000_000 to 1000L,
                    ),
                ),
            )
            add(ascii(TAG_GPS_MAP_DATUM, "WGS-84"))
            add(ascii(TAG_GPS_DATE_STAMP, gpsDate.format(utc)))
            fix.accuracy?.let { add(rational(TAG_GPS_H_POSITIONING_ERROR, listOf((it * 100).roundToLong() to 100L))) }
        }
    }

    /** Degrees, minutes and seconds (to 1/10000 s) as rationals, rounded once so seconds never reach 60. */
    fun degreesMinutesSeconds(value: Double): List<Pair<Long, Long>> {
        val total = (abs(value) * 3_600 * 10_000).roundToLong()
        return listOf(
            total / 36_000_000 to 1L,
            total % 36_000_000 / 600_000 to 1L,
            total % 600_000 to 10_000L,
        )
    }

    private fun ascii(tag: Int, value: String): Entry {
        val bytes = value.toByteArray(Charsets.US_ASCII) + 0
        return Entry(tag, ASCII, bytes.size, bytes)
    }

    private fun long(tag: Int, value: Int) = Entry(tag, LONG, 1, ByteBuffer.allocate(4).putInt(value).array())

    private fun rational(tag: Int, values: List<Pair<Long, Long>>): Entry {
        val buffer = ByteBuffer.allocate(8 * values.size)
        values.forEach { (numerator, denominator) -> buffer.putInt(numerator.toInt()).putInt(denominator.toInt()) }
        return Entry(tag, RATIONAL, values.size, buffer.array())
    }

    private fun size(entries: List<Entry>) =
        2 + 12 * entries.size + 4 + entries.sumOf { if (it.value.size > 4) it.value.size + (it.value.size and 1) else 0 }

    private fun ByteBuffer.writeIfd(entries: List<Entry>) {
        val sorted = entries.sortedBy { it.tag }
        var dataOffset = position() + 2 + 12 * sorted.size + 4
        val outOfLine = mutableListOf<ByteArray>()
        putShort(sorted.size.toShort())
        for (entry in sorted) {
            putShort(entry.tag.toShort()).putShort(entry.type.toShort()).putInt(entry.count)
            if (entry.value.size <= 4) {
                put(entry.value)
                repeat(4 - entry.value.size) { put(0) }
            } else {
                putInt(dataOffset)
                outOfLine += entry.value
                dataOffset += entry.value.size + (entry.value.size and 1)
            }
        }
        putInt(0)
        outOfLine.forEach { value ->
            put(value)
            if (value.size and 1 == 1) put(0)
        }
    }
}
