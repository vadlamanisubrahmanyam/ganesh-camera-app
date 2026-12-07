package com.subbu.ganeshcamera.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Screen-size classes, using Android's own sw600dp / sw720dp breakpoints.
 * To support a new kind of device (foldable, Chromebook window, bigger tablet), add a
 * value here, a profile in [PROFILES], and a breakpoint in [classify]. Screens read
 * every size from [LocalDeviceProfile] and never hard-code them.
 */
enum class DeviceClass { PHONE, TABLET_SMALL, TABLET_LARGE }

data class DeviceProfile(
    val deviceClass: DeviceClass,
    val padding: Dp,
    val spacing: Dp,
    val buttonHeight: Dp,
    val homeButtonHeight: Dp,
    /** Share of the screen width the Home buttons take (1 = edge to edge). */
    val homeButtonWidth: Float,
    val titleSize: TextUnit,
    val bodySize: TextUnit,
    val shutterSize: Dp,
    /** Width of the selfie window in picture-in-picture, as a share of the preview width. */
    val pipWidth: Float,
)

val PROFILES = mapOf(
    DeviceClass.PHONE to DeviceProfile(
        DeviceClass.PHONE, padding = 20.dp, spacing = 12.dp, buttonHeight = 44.dp,
        homeButtonHeight = 64.dp, homeButtonWidth = 1f, titleSize = 28.sp, bodySize = 15.sp,
        shutterSize = 72.dp, pipWidth = 0.32f,
    ),
    // e.g. Samsung Galaxy Tab A7 Lite (8.7")
    DeviceClass.TABLET_SMALL to DeviceProfile(
        DeviceClass.TABLET_SMALL, padding = 32.dp, spacing = 16.dp, buttonHeight = 52.dp,
        homeButtonHeight = 76.dp, homeButtonWidth = 0.65f, titleSize = 34.sp, bodySize = 18.sp,
        shutterSize = 84.dp, pipWidth = 0.28f,
    ),
    // e.g. Samsung Galaxy Tab A7 (10.4")
    DeviceClass.TABLET_LARGE to DeviceProfile(
        DeviceClass.TABLET_LARGE, padding = 44.dp, spacing = 20.dp, buttonHeight = 60.dp,
        homeButtonHeight = 84.dp, homeButtonWidth = 0.5f, titleSize = 40.sp, bodySize = 20.sp,
        shutterSize = 96.dp, pipWidth = 0.25f,
    ),
)

fun classify(smallestWidthDp: Int): DeviceClass = when {
    smallestWidthDp >= 720 -> DeviceClass.TABLET_LARGE
    smallestWidthDp >= 600 -> DeviceClass.TABLET_SMALL
    else -> DeviceClass.PHONE
}

@Composable
fun currentDeviceProfile(): DeviceProfile =
    PROFILES.getValue(classify(LocalConfiguration.current.smallestScreenWidthDp))

val LocalDeviceProfile = staticCompositionLocalOf { PROFILES.getValue(DeviceClass.PHONE) }
