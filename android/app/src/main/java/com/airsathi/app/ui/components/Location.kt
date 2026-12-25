package com.airsathi.app.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.airsathi.app.data.Station
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** What "Use my location" found. */
sealed class LocationResult {
    data class Found(val station: Station, val km: Double) : LocationResult()
    data object Denied : LocationResult()      // the person said no to location
    data object Unavailable : LocationResult() // location is off, or the phone could not get a fix
}

/** Distance in km between two points on the Earth (haversine). */
fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val r = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * r * asin(sqrt(a))
}

fun nearestStation(stations: List<Station>, lat: Double, lon: Double): Pair<Station, Double>? =
    stations.filter { it.lat != null && it.lon != null }
        .map { it to distanceKm(lat, lon, it.lat!!, it.lon!!) }
        .minByOrNull { it.second }

/**
 * Returns a function for the "Use my location" button. It asks for approximate location only when pressed,
 * gets one fix on the phone, and reports the nearest station. The location is never sent anywhere.
 */
@Composable
fun rememberLocationFinder(stations: List<Station>, onResult: (LocationResult) -> Unit): () -> Unit {
    val ctx = LocalContext.current
    fun finish(loc: Location?) {
        val n = loc?.let { nearestStation(stations, it.latitude, it.longitude) }
        onResult(if (n == null) LocationResult.Unavailable else LocationResult.Found(n.first, n.second))
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) oneFix(ctx, ::finish) else onResult(LocationResult.Denied)
    }
    return {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            oneFix(ctx, ::finish)
        } else launcher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
    }
}

@SuppressLint("MissingPermission")   // only called after the permission check above
private fun oneFix(ctx: Context, done: (Location?) -> Unit) {
    val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return done(null)
    val enabled = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
    val provider = when {
        Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in enabled -> LocationManager.FUSED_PROVIDER
        LocationManager.NETWORK_PROVIDER in enabled -> LocationManager.NETWORK_PROVIDER
        else -> null
    }
    val last = enabled.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
    if (provider == null) return done(last)
    try {
        if (Build.VERSION.SDK_INT >= 30) {
            lm.getCurrentLocation(provider, null, ContextCompat.getMainExecutor(ctx)) { loc -> done(loc ?: last) }
        } else {
            @Suppress("DEPRECATION")
            lm.requestSingleUpdate(provider, object : LocationListener {
                override fun onLocationChanged(location: Location) = done(location)
                @Deprecated("Deprecated in Java") override fun onStatusChanged(p: String?, s: Int, e: android.os.Bundle?) {}
                override fun onProviderDisabled(p: String) = done(last)
                override fun onProviderEnabled(p: String) {}
            }, Looper.getMainLooper())
        }
    } catch (e: Exception) {
        done(last)
    }
}
