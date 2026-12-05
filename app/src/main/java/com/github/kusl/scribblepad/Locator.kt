package com.github.kusl.scribblepad

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

val LOCATION_PERMISSIONS = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

/** Gets a location from the platform's LocationManager. No Play Services, no network calls of its own. */
class Locator(private val context: Context) {
    private val locationManager = context.getSystemService(LocationManager::class.java)

    fun hasPermission() = LOCATION_PERMISSIONS.any {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    /** A fix no older than two minutes, a fresh one within five seconds, or else one up to 30 minutes old. */
    @SuppressLint("MissingPermission") // Checked by hasPermission(); a revoked grant throws, which runCatching absorbs.
    suspend fun fix(): GeoFix? {
        val manager = locationManager ?: return null
        if (!hasPermission() || !LocationManagerCompat.isLocationEnabled(manager)) return null
        val lastKnown = manager.getProviders(true)
            .mapNotNull { runCatching { manager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.elapsedRealtimeNanos }
        if (lastKnown != null && lastKnown.ageMillis() <= FRESH_MS) return lastKnown.toFix()
        val current = provider(manager)?.let { provider ->
            withTimeoutOrNull(TIMEOUT_MS) { runCatching { current(manager, provider) }.getOrNull() }
        }
        return (current ?: lastKnown?.takeIf { it.ageMillis() <= STALE_MS })?.toFix()
    }

    private fun provider(manager: LocationManager): String? = buildList {
        if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
        add(LocationManager.NETWORK_PROVIDER)
        add(LocationManager.GPS_PROVIDER)
    }.firstOrNull { LocationManagerCompat.hasProvider(manager, it) && manager.isProviderEnabled(it) }

    @SuppressLint("MissingPermission")
    private suspend fun current(manager: LocationManager, provider: String): Location? =
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
                if (continuation.isActive) continuation.resume(it)
            }
        }

    private fun Location.ageMillis() =
        TimeUnit.NANOSECONDS.toMillis(SystemClock.elapsedRealtimeNanos() - elapsedRealtimeNanos)

    private fun Location.toFix() = GeoFix(
        latitude = latitude,
        longitude = longitude,
        altitude = if (hasAltitude()) altitude else null,
        accuracy = if (hasAccuracy()) accuracy.toDouble() else null,
        time = Instant.ofEpochMilli(time),
    )

    private companion object {
        const val FRESH_MS = 2 * 60 * 1000L
        const val STALE_MS = 30 * 60 * 1000L
        const val TIMEOUT_MS = 5_000L
    }
}
