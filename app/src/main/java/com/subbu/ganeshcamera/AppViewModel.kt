package com.subbu.ganeshcamera

import android.app.Application
import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subbu.ganeshcamera.camera.CameraCapabilities
import com.subbu.ganeshcamera.camera.CameraMode
import com.subbu.ganeshcamera.camera.DualSupport
import com.subbu.ganeshcamera.camera.Shot
import com.subbu.ganeshcamera.camera.probeCapabilities
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch

sealed interface Screen {
    data object Home : Screen
    data class Camera(val mode: CameraMode) : Screen
    data object Photos : Screen
}

enum class DualLayout { SIDE_BY_SIDE, TOP_BOTTOM, PIP }

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var screen by mutableStateOf<Screen>(Screen.Home)
        private set
    var capabilities by mutableStateOf<CameraCapabilities?>(null)
        private set
    var lastShots by mutableStateOf<List<Shot>>(emptyList())
        private set
    private var lastMode = CameraMode.BACK

    /** Flash, timer, photo shape, grid, ... from the camera's settings bar. */
    val settings = CameraSettings(app)

    private val _shutterPresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    /** Volume-key presses while the camera is open. */
    val shutterPresses: SharedFlow<Unit> = _shutterPresses

    fun pressShutter() {
        _shutterPresses.tryEmit(Unit)
    }

    // ---- Dual layout, remembered between launches ----
    private val prefs = app.getSharedPreferences("dual_layout", Context.MODE_PRIVATE)

    var dualLayout by mutableStateOf(
        runCatching { DualLayout.valueOf(prefs.getString("layout", null)!!) }.getOrDefault(DualLayout.TOP_BOTTOM)
    )
        private set
    /** Share of the space the first pane takes in side-by-side / top-bottom (0.25..0.75). */
    var splitRatio by mutableFloatStateOf(prefs.getFloat("ratio", 0.5f))
    /** Picture-in-picture window position as fractions of the free space (0 = left/top, 1 = right/bottom). */
    var pipX by mutableFloatStateOf(prefs.getFloat("pipX", 1f))
    var pipY by mutableFloatStateOf(prefs.getFloat("pipY", 0f))
    /** false: back camera first (left / top / big); true: front camera first. */
    var dualSwapped by mutableStateOf(prefs.getBoolean("swapped", false))
        private set

    fun chooseDualLayout(layout: DualLayout) {
        dualLayout = layout
        saveDualLayout()
    }

    fun swapDualCameras() {
        dualSwapped = !dualSwapped
        saveDualLayout()
    }

    fun saveDualLayout() {
        prefs.edit()
            .putString("layout", dualLayout.name)
            .putFloat("ratio", splitRatio)
            .putFloat("pipX", pipX)
            .putFloat("pipY", pipY)
            .putBoolean("swapped", dualSwapped)
            .apply()
    }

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
