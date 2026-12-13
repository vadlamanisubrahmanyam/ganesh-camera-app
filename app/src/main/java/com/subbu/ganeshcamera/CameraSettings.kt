package com.subbu.ganeshcamera

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.subbu.ganeshcamera.camera.AspectChoice
import com.subbu.ganeshcamera.camera.FlashChoice
import com.subbu.ganeshcamera.camera.PhotoFilter
import com.subbu.ganeshcamera.camera.TimerChoice

/** Camera settings from the settings bar, remembered between launches. */
class CameraSettings(context: Context) {
    private val prefs = context.getSharedPreferences("camera_settings", Context.MODE_PRIVATE)

    private inline fun <reified E : Enum<E>> load(key: String, default: E): E =
        runCatching { enumValueOf<E>(prefs.getString(key, null)!!) }.getOrDefault(default)

    var flash by mutableStateOf(load("flash", FlashChoice.OFF))
        private set
    var timer by mutableStateOf(load("timer", TimerChoice.OFF))
        private set
    var aspect by mutableStateOf(load("aspect", AspectChoice.R3_4))
        private set
    var filter by mutableStateOf(load("filter", PhotoFilter.NONE))
        private set
    var hiRes by mutableStateOf(prefs.getBoolean("hiRes", false))
        private set
    var grid by mutableStateOf(prefs.getBoolean("grid", false))
        private set
    var level by mutableStateOf(prefs.getBoolean("level", false))
        private set
    var location by mutableStateOf(prefs.getBoolean("location", false))
        private set

    fun updateFlash(v: FlashChoice) {
        flash = v
        prefs.edit().putString("flash", v.name).apply()
    }

    fun updateTimer(v: TimerChoice) {
        timer = v
        prefs.edit().putString("timer", v.name).apply()
    }

    fun updateAspect(v: AspectChoice) {
        aspect = v
        prefs.edit().putString("aspect", v.name).apply()
    }

    fun updateFilter(v: PhotoFilter) {
        filter = v
        prefs.edit().putString("filter", v.name).apply()
    }

    fun updateHiRes(v: Boolean) {
        hiRes = v
        prefs.edit().putBoolean("hiRes", v).apply()
    }

    fun updateGrid(v: Boolean) {
        grid = v
        prefs.edit().putBoolean("grid", v).apply()
    }

    fun updateLevel(v: Boolean) {
        level = v
        prefs.edit().putBoolean("level", v).apply()
    }

    fun updateLocation(v: Boolean) {
        location = v
        prefs.edit().putBoolean("location", v).apply()
    }
}
