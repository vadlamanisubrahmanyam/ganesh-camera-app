package com.subbu.ganeshcamera

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import coil.Coil
import coil.ImageLoader
import coil.decode.VideoFrameDecoder
import com.subbu.ganeshcamera.camera.CameraMode
import com.subbu.ganeshcamera.ui.Bg
import com.subbu.ganeshcamera.ui.CameraScreen
import com.subbu.ganeshcamera.ui.GaneshTheme
import com.subbu.ganeshcamera.ui.HomeScreen
import com.subbu.ganeshcamera.ui.LocalDeviceProfile
import com.subbu.ganeshcamera.ui.PhotosScreen
import com.subbu.ganeshcamera.ui.currentDeviceProfile

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Thumbnails for videos as well as photos.
        Coil.setImageLoader(
            ImageLoader.Builder(this).components { add(VideoFrameDecoder.Factory()) }.build()
        )
        setContent {
            GaneshTheme {
                AppRoot(vm, onExit = { finishAndRemoveTask() })
            }
        }
    }

    /** Volume up / down take the photo (or start / stop a video) while the camera is open. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val volume = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (volume && vm.screen is Screen.Camera) {
            if (event.repeatCount == 0) vm.pressShutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

@Composable
private fun AppRoot(vm: AppViewModel, onExit: () -> Unit) {
    val context = LocalContext.current
    var pendingMode by remember { mutableStateOf<CameraMode?>(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val mode = pendingMode
        pendingMode = null
        if (granted && mode != null) {
            vm.openCamera(mode)
        } else if (!granted) {
            Toast.makeText(context, "Camera permission is needed to take photos", Toast.LENGTH_LONG).show()
        }
    }

    fun open(mode: CameraMode) {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.openCamera(mode)
        } else {
            pendingMode = mode
            permission.launch(Manifest.permission.CAMERA)
        }
    }

    CompositionLocalProvider(LocalDeviceProfile provides currentDeviceProfile()) {
        Surface(color = Bg, modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                when (val screen = vm.screen) {
                    Screen.Home -> HomeScreen(
                        capabilities = vm.capabilities,
                        hasLastPhotos = vm.lastShots.isNotEmpty(),
                        onOpen = ::open,
                        onLastPhotos = vm::showLastPhotos,
                        onExit = onExit,
                    )
                    is Screen.Camera -> {
                        BackHandler { vm.goHome() }
                        // A fresh engine per mode, so switching modes never reuses a half-bound camera.
                        key(screen.mode) { CameraScreen(screen.mode, vm) }
                    }
                    Screen.Photos -> {
                        BackHandler { vm.backToCamera() }
                        PhotosScreen(vm.lastShots, onBack = vm::backToCamera)
                    }
                }
            }
        }
    }
}
