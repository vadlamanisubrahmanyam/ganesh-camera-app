package com.subbu.ganeshcamera

import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subbu.ganeshcamera.camera.CameraCapabilities
import com.subbu.ganeshcamera.camera.CameraMode
import com.subbu.ganeshcamera.camera.DualSupport
import com.subbu.ganeshcamera.camera.Shot
import com.subbu.ganeshcamera.camera.probeCapabilities
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Camera(val mode: CameraMode) : Screen
    data object Photos : Screen
}

enum class DualLayout { PIP, SPLIT }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var capabilities by mutableStateOf<CameraCapabilities?>(null)
        private set
    var lastShots by mutableStateOf<List<Shot>>(emptyList())
        private set
    var dualLayout by mutableStateOf(DualLayout.PIP)
    private var lastMode = CameraMode.BACK

    init {
        viewModelScope.launch {
            capabilities = try {
                probeCapabilities(app)
            } catch (e: Exception) {
                Log.w("AppViewModel", "Camera probe failed", e)
                CameraCapabilities(hasBack = true, hasFront = true, dual = DualSupport.SEQUENTIAL)
            }
        }
    }

    fun openCamera(mode: CameraMode) {
        lastMode = mode
        screen = Screen.Camera(mode)
    }

    fun backToCamera() = openCamera(lastMode)

    fun goHome() {
        screen = Screen.Home
    }

    fun onCaptured(shots: List<Shot>) {
        if (shots.isEmpty()) return
        lastShots = shots
        screen = Screen.Photos
    }

    fun showLastPhotos() {
        if (lastShots.isNotEmpty()) screen = Screen.Photos
    }
}
