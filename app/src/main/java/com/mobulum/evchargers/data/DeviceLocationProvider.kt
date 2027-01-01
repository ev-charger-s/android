package com.mobulum.evchargers.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.mobulum.evchargers.model.GeoPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class DeviceLocationProvider(private val context: Context) {

    fun hasFineLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    fun hasCoarseLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    fun hasLocationPermission(): Boolean =
        hasFineLocationPermission() || hasCoarseLocationPermission()

    private fun isProviderEnabledSafe(manager: LocationManager, provider: String): Boolean =
        try {
            manager.isProviderEnabled(provider)
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }

    @SuppressLint("MissingPermission")
    fun getLastKnownLocation(): GeoPoint? {
        val hasFine = hasFineLocationPermission()
        val hasCoarse = hasCoarseLocationPermission()
        if (!hasFine && !hasCoarse) return null

        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        val fusedProvider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            LocationManager.FUSED_PROVIDER
        } else {
            null
        }
        val providers = if (hasFine) {
            listOfNotNull(
                LocationManager.GPS_PROVIDER,
                fusedProvider,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            )
        } else {
            listOfNotNull(
                fusedProvider,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            )
        }

        var best: Location? = null
        for (provider in providers) {
            val candidate = try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } ?: continue
            if (best == null || candidate.time > best.time) {
                best = candidate
            }
        }
        return best?.let { GeoPoint(it.latitude, it.longitude) }
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentLocation(timeoutMs: Long = 5_000L): GeoPoint? {
        val hasFine = hasFineLocationPermission()
        val hasCoarse = hasCoarseLocationPermission()
        if (!hasFine && !hasCoarse) return null

        val cached = withContext(Dispatchers.IO) { getLastKnownLocation() }
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return cached

        val fresh = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<GeoPoint?> { cont ->
                val provider = when {
                    hasFine && isProviderEnabledSafe(manager, LocationManager.GPS_PROVIDER) ->
                        LocationManager.GPS_PROVIDER
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                        isProviderEnabledSafe(manager, LocationManager.FUSED_PROVIDER) ->
                        LocationManager.FUSED_PROVIDER
                    isProviderEnabledSafe(manager, LocationManager.NETWORK_PROVIDER) ->
                        LocationManager.NETWORK_PROVIDER
                    else -> {
                        cont.resume(null)
                        return@suspendCancellableCoroutine
                    }
                }
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        try {
                            manager.removeUpdates(this)
                        } catch (_: SecurityException) {
                            Unit
                        }
                        if (cont.isActive) {
                            cont.resume(GeoPoint(location.latitude, location.longitude))
                        }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                }
                try {
                    manager.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
                    cont.invokeOnCancellation {
                        try {
                            manager.removeUpdates(listener)
                        } catch (_: SecurityException) {
                            Unit
                        }
                    }
                } catch (_: SecurityException) {
                    if (cont.isActive) cont.resume(null)
                } catch (_: IllegalArgumentException) {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }

        return fresh ?: cached
    }
}
