package com.timespot.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper

/**
 * Wraps LocationManager: continuous updates for the map screen and a one-shot fix for saving capsules.
 * Permission requests stay in the Activity; this class only reads the granted state.
 */
class LocationTracker(context: Context, private val onLocation: (Location) -> Unit) {
    enum class StartResult { STARTED, NO_PERMISSION, PROVIDERS_OFF, SECURITY_ERROR }

    private val appContext = context.applicationContext
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private var updatesActive = false
    private var oneShotListener: LocationListener? = null

    /** Most recent fix from any source. */
    var lastLocation: Location? = null
        private set

    private val updatesListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastLocation = location
            onLocation(location)
        }
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }

    fun hasFinePermission() =
        appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasCoarsePermission() =
        appContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasAnyPermission() = hasFinePermission() || hasCoarsePermission()

    private fun enabledProviders(fine: Boolean): List<String> = buildList {
        if (fine && isEnabled(LocationManager.GPS_PROVIDER)) add(LocationManager.GPS_PROVIDER)
        if (isEnabled(LocationManager.NETWORK_PROVIDER)) add(LocationManager.NETWORK_PROVIDER)
    }

    private fun isEnabled(provider: String) =
        runCatching { locationManager.isProviderEnabled(provider) }.getOrDefault(false)

    private fun lastKnown(providers: List<String>): Location? =
        providers.mapNotNull { runCatching { locationManager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }

    /** Starts continuous updates. A last known fix, if any, is delivered immediately. */
    fun start(): StartResult {
        val fine = hasFinePermission()
        if (!fine && !hasCoarsePermission()) return StartResult.NO_PERMISSION
        stop()
        val providers = enabledProviders(fine)
        if (providers.isEmpty()) return StartResult.PROVIDERS_OFF
        lastKnown(providers)?.let {
            lastLocation = it
            onLocation(it)
        }
        return try {
            providers.forEach {
                locationManager.requestLocationUpdates(it, 12_000L, 25f, updatesListener, Looper.getMainLooper())
            }
            updatesActive = true
            StartResult.STARTED
        } catch (_: SecurityException) {
            StartResult.SECURITY_ERROR
        }
    }

    fun stop() {
        if (updatesActive) {
            runCatching { locationManager.removeUpdates(updatesListener) }
            updatesActive = false
        }
    }

    /**
     * Gets one fresh fix (at most 10 s), falling back to the last known one.
     * The callback gets either a location or a user-facing error message.
     */
    fun fetchOnce(onResult: (Location?, String?) -> Unit) {
        val fine = hasFinePermission()
        if (!fine && !hasCoarsePermission()) {
            onResult(null, "캡슐 위치를 저장하려면 위치 권한이 필요해요. 허용한 뒤 다시 저장해 주세요.")
            return
        }
        val providers = enabledProviders(fine)
        if (providers.isEmpty()) {
            onResult(null, "위치 서비스를 켜면 캡슐 위치를 저장할 수 있어요.")
            return
        }
        val known = lastKnown(providers)
        if (known != null && System.currentTimeMillis() - known.time < 60_000L) {
            lastLocation = known
            onResult(known, null)
            return
        }
        cancelOneShot()
        val handler = Handler(Looper.getMainLooper())
        var done = false
        lateinit var listener: LocationListener
        fun finish(fix: Location?) {
            if (done) return
            done = true
            handler.removeCallbacksAndMessages(null)
            runCatching { locationManager.removeUpdates(listener) }
            if (oneShotListener === listener) oneShotListener = null
            val result = fix ?: known ?: lastLocation
            if (result != null) lastLocation = result
            onResult(result, if (result == null) "현재 위치를 확인할 수 없어요. 잠시 후 다시 시도해 주세요." else null)
        }
        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = finish(location)
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        oneShotListener = listener
        try {
            providers.forEach { locationManager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }
        } catch (_: SecurityException) {
            finish(null)
            return
        }
        handler.postDelayed({ finish(null) }, 10_000L)
    }

    private fun cancelOneShot() {
        oneShotListener?.let { runCatching { locationManager.removeUpdates(it) } }
        oneShotListener = null
    }

    /** Call from onDestroy. */
    fun release() {
        stop()
        cancelOneShot()
    }
}
