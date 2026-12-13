# Ganesh Camera (Android 12+)

Take a selfie and a main-camera photo at the same moment.

Version 2 is a native Kotlin app (Jetpack Compose + CameraX). It replaces the Kivy
version, which is kept in [`legacy-kivy/`](legacy-kivy/) for reference only.

## What it does

- **Home:** Back Camera, Front Camera, Dual Camera, Last photos, Exit App.
  The Dual button says what this device supports (see below).
- **Camera:** live preview, tap to focus, big shutter button, last-photo thumbnail,
  Share last, Home.
- **Zoom** for each camera, in Back, Front and Dual modes:
  - **Pinch** on a preview to zoom that camera (also works on the small
    picture-in-picture window: one finger moves it, two fingers zoom).
  - **Zoom buttons** at the bottom of each preview: ultra-wide (e.g. 0.6, only if the
    phone exposes it), 1×, then 2× / 5× / 10× as the camera supports; the highlighted
    button shows the exact zoom (e.g. 2.4×). The small PiP window shows a zoom badge.
  - Zoom happens on the camera, so photos (including the combined Dual photo) are
    zoomed exactly as previewed. Front cameras with no zoom show no buttons.
- **Dual layouts** (chooser under the top bar; your choice is remembered):
  - **Side by side** or **Top / bottom**: drag the white grip on the divider to give
    either camera more room (25–75%); double-tap the grip to go back to half and half.
  - **Picture in picture**: one camera full screen, the other in a small window you can
    drag anywhere; it snaps to the nearer side when you let go.
  - **Swap** puts the front camera first (left, top, or full screen) instead of the back.
  - **A Dual capture saves ONE photo** laid out exactly like the screen at that moment
    (same layout, divider position, window position and swap; the selfie mirrored as on
    screen). If the phone is held sideways, the whole picture is turned upright.
- **Camera modes** (strip above the shutter; only what the phone supports is shown):
  - **Photo**, **Video** (sound, zoom while recording), **Pro** (ISO, shutter speed,
    white balance, manual focus), **Panorama** (back camera: tap, turn slowly right,
    tap to finish), **Slow-mo** (real high-speed capture, if the camera offers it),
    **Hyperlapse** (×8 sped-up video), **QR scan** (Open / Copy / Share).
  - **Portrait**, **Night**, **HDR**, **Retouch**: the phone maker's own processing
    (CameraX extensions), in Back / Front mode only, where the phone offers them.
  - Dual mode offers **Photo** and, on phones that run both cameras at once, **Video**
    (one camera full frame, the other in a small window; Swap in the top bar).
- **Settings bar** (remembered): flash (off / auto / on / torch; selfies use a white
  screen flash), timer 3 s / 10 s, photo shape 3:4 / 9:16 / 1:1 / Full, hi-res, brightness
  slider, colour filters (live on the preview), grid, level, location tag.
- **Shutter:** tap; hold for a burst of up to 30 photos (Photo mode); the **volume
  keys** also work as the shutter. Press and hold on the preview to lock focus and
  exposure (AE/AF); tap again to unlock.
- **Photos:** what was just taken (photo, video or a burst grid); tap to open it full
  screen; WhatsApp, Gmail and More (any app) sharing.
- Photos (JPEG) and videos (MP4) go to the phone's camera folder **DCIM/Camera**, named `GANESH_…`, so they
  show in the main Gallery / Google Photos view right away and stay there permanently.
- Layout adapts to phones, small tablets (Tab A7 Lite) and large tablets (Tab A7) through
  the profiles in `app/src/main/java/com/subbu/ganeshcamera/ui/DeviceProfile.kt`;
  add a profile there to support a new kind of device.

## Dual mode: two ways it works

| Device | What Dual does |
|---|---|
| Supports concurrent camera (Android 11+ feature, hardware-dependent) | Both cameras live at once; one press captures both at the same instant and saves the combined photo. Status: **Dual · live** |
| Doesn't support it | Back camera live; one press captures the back, switches to the front camera, captures the selfie about a second later, and saves the combined photo. Status: **Dual · back, then front** |

Android 12+ alone does not guarantee concurrent camera; the phone's camera hardware
and drivers decide. The Home screen tells you which kind your device is.

## Why the old rotation and flicker problems are gone

- **Rotation:** CameraX's PreviewView turns the preview upright for each camera
  automatically, and each JPEG records the phone's tilt, so photos taken sideways
  are upright too. No manual rotate buttons are needed.
- **Flicker:** each camera streams into its own view; nothing is paused, restarted
  or copied through Kivy's texture every frame, and the two cameras no longer fight
  over the hardware through the deprecated camera API.

## Going back to the stable version

The release before the camera-feature update is tagged **`v2.2-stable`** (dual layouts,
combined Dual photo, zoom). To rebuild it: on GitHub open **Actions → Build signed APK →
Run workflow** and pick the tag `v2.2-stable`, or check out the tag and push it as a branch.

## Getting the APK

1. Commit and push to `main` with GitHub Desktop.
2. On GitHub open **Actions → Build signed APK**, wait for the green tick.
3. Download **ganeshcamera-release-apk** from the run's Artifacts, unzip, and install
   `GaneshCamera-2.0.N.apk` on the phone (allow installs from unknown sources).

The package name is new (`com.subbu.ganeshcamera`), so it installs next to the old
Kivy app; uninstall the old one once you're happy.

## Project layout

```
app/
  build.gradle.kts          signing config (committed keystore), CameraX, Compose
  release.keystore          self-signed release key (personal sideload app)
  src/main/java/com/subbu/ganeshcamera/
    MainActivity.kt         screens + camera permission
    AppViewModel.kt         navigation state, last photos, device capability probe
    CameraSettings.kt       settings-bar choices, remembered between launches
    Sharing.kt              WhatsApp / Gmail / chooser sharing, open in viewer
    camera/CameraEngine.kt  CameraX binding for every mode; flash, exposure, Pro; saving
    camera/Features.kt      modes, flash / shape / timer / filter choices, Pro settings
    camera/DualComposer.kt  dual layout geometry (shared by preview and photo) + combining
    camera/Panorama.kt      sweep tracking and stitching
    camera/Hyperlapse.kt    frame-skipping H.264 encoder
    camera/QrScanner.kt     QR reading (ZXing)
    camera/LocationTracker.kt  location for the location tag
    ui/                     Home, Camera (+ CameraControls), Photos screens, theme, profiles
legacy-kivy/                previous Kivy version (not built)
scripts/make_keystore.py    regenerate the keystore if ever needed
```
