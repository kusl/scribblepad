package com.github.kusl.scribblepad

import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A location fix in WGS-84. [altitude] and [accuracy] are in meters. */
data class GeoFix(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double?,
    val accuracy: Double?,
    val time: Instant,
)

/** What gets written into a saved PNG. [created] should already be truncated to whole seconds. */
data class ScribbleMetadata(
    val created: ZonedDateTime,
    val software: String,
    val location: GeoFix?,
)

private val fileNameTime = DateTimeFormatter.ofPattern("yyyy-MM-dd-HH-mm-ss", Locale.ROOT)

fun fileName(created: ZonedDateTime): String = "scribble-pad-${fileNameTime.format(created)}.png"
