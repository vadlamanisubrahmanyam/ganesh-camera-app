package com.subbu.ganeshcamera.camera

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper

/** Keeps the latest known location while the camera is open, for the photo location tag. */
class LocationTracker(context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    @Volatile
    var last: Location? = null
        private set

    private val listener = LocationListener { loc -> keep(loc) }
    private var started = false

    private fun keep(loc: Location) {
        val old = last
        // Prefer newer fixes; a much more accurate fix wins if it is not too old.
        if (old == null || loc.time > old.time + 30_000 || loc.accuracy <= old.accuracy) last = loc
    }

    /** Call only once location permission is granted. */
    @SuppressLint("MissingPermission")
    fun start() {
        if (started || manager == null) return
        started = true
        for (provider in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)) {
            runCatching {
                if (manager.isProviderEnabled(provider)) {
                    manager.getLastKnownLocation(provider)?.let(::keep)
                    manager.requestLocationUpdates(provider, 5_000L, 5f, listener, Looper.getMainLooper())
                }
            }
        }
    }

    fun stop() {
        if (!started) return
        started = false
        runCatching { manager?.removeUpdates(listener) }
    }
}
