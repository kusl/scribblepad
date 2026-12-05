package com.github.kusl.scribblepad

import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** XMP packet with the same dates and location as the EXIF block, for tools that read XMP from PNGs. */
internal object Xmp {
    fun encode(meta: ScribbleMetadata): String {
        val created = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(meta.created.truncatedTo(ChronoUnit.SECONDS))
        val properties = buildList {
            add("xmp:CreatorTool" to meta.software)
            add("xmp:CreateDate" to created)
            add("xmp:ModifyDate" to created)
            add("xmp:MetadataDate" to created)
            add("photoshop:DateCreated" to created)
            add("exif:DateTimeOriginal" to created)
            meta.location?.let { fix ->
                add("exif:GPSVersionID" to "2.3.0.0")
                add("exif:GPSLatitude" to coordinate(fix.latitude, 'N', 'S'))
                add("exif:GPSLongitude" to coordinate(fix.longitude, 'E', 'W'))
                fix.altitude?.let {
                    add("exif:GPSAltitudeRef" to if (it < 0) "1" else "0")
                    add("exif:GPSAltitude" to "${(abs(it) * 100).roundToLong()}/100")
                }
                fix.accuracy?.let { add("exif:GPSHPositioningError" to "${(it * 100).roundToLong()}/100") }
                add("exif:GPSMapDatum" to "WGS-84")
                add("exif:GPSTimeStamp" to DateTimeFormatter.ISO_INSTANT.format(fix.time.truncatedTo(ChronoUnit.MILLIS)))
            }
        }
        val attributes = properties.joinToString("\n") { (name, value) -> "    $name=\"${escape(value)}\"" }
        return """
            |<?xpacket begin="${'﻿'}" id="W5M0MpCehiHzreSzNTczkc9d"?>
            |<x:xmpmeta xmlns:x="adobe:ns:meta/">
            | <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            |  <rdf:Description rdf:about=""
            |    xmlns:xmp="http://ns.adobe.com/xap/1.0/"
            |    xmlns:photoshop="http://ns.adobe.com/photoshop/1.0/"
            |    xmlns:exif="http://ns.adobe.com/exif/1.0/"
            |$attributes/>
            | </rdf:RDF>
            |</x:xmpmeta>
            |<?xpacket end="w"?>
        """.trimMargin()
    }

    /** XMP GPS coordinate: "DDD,MM.mmmmmmK". */
    fun coordinate(value: Double, positive: Char, negative: Char): String {
        val microMinutes = (abs(value) * 60_000_000).roundToLong()
        val degrees = microMinutes / 60_000_000
        val minutes = microMinutes % 60_000_000
        return String.format(
            Locale.ROOT,
            "%d,%d.%06d%c",
            degrees,
            minutes / 1_000_000,
            minutes % 1_000_000,
            if (value >= 0) positive else negative,
        )
    }

    private fun escape(value: String) = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
