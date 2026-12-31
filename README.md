# KMP Camera

A Kotlin Multiplatform camera library. Provides a unified API for camera functionality on **Android**, **iOS**, **Desktop** and **Web**.

## Platform Support

| Platform | Engine | Preview | Resolution | Torch | Zoom | Exposure |
|---|---|---|---|---|---|---|
| Android | CameraX | ✅ | ✅ | ✅ | ✅ | ✅ |
| iOS | AVFoundation | ✅ | ✅ | ✅ | ✅ | ✅ |
| Desktop | JavaCV (OpenCV) | ✅ | ✅ | ⚠️ | ✅ | ❌ |
| Web | Media Capture API | ✅ | ✅ | ⚠️ | ⚠️ | ⚠️ |

> ⚠️: Depending on the camera backend, this may not be available.
> Planned features: photo capture, video recording.

## Quick Start

Display camera preview and automatically handle permissions.

```kotlin
@Composable
fun CameraScreen() {
    CameraPermissionInterceptor(
        checkingContent = { Text("Checking camera...") },
        deniedContent = { Text("Camera permission denied.") },
        unSupportedContent = { Text("Camera not supported.") },
        grantedContent = {
            val cameraScope = rememberCameraPreviewScope()
            Column {
                CameraControls(cameraScope)
                CameraPreviewScreen(cameraScope, Modifier.fillMaxSize())
            }
        }
    )
}
```

`rememberCameraPreviewScope` owns the camera session. Use `camera.start()`, `camera.stop()` and `camera.setLens(CameraLens.FRONT)` to control it.

### Preview resolution

Preview resolution is part of `CameraStartConfig` and can also be changed at runtime with
`camera.setPreviewResolution(PreviewResolution.P1080)`. Changing it restarts an active preview,
and when the user closes the camera the new resolution is applied on the next start.

```kotlin
val settingsStore = rememberCameraSettingsStore()
val settings by settingsStore.settings.collectAsStateWithLifecycle()

val scope = rememberCameraPreviewScope(
    CameraStartConfig(previewResolution = settings.previewResolution)
)

// Persists immediately and triggers a preview restart with the new resolution.
settingsStore.setPreviewResolution(PreviewResolution.P1080)
```

The app's camera screen also exposes a **Camera Settings** dialog to view and change the
resolution. The selection is persisted immediately and restored on the next launch:

| Platform | Persistent storage |
|---|---|
| Android | `SharedPreferences` (`kmp_camera_settings`) |
| iOS | `NSUserDefaults` |
| Desktop (JVM) | `java.util.prefs.Preferences` |
| Web | `localStorage` (`preview_resolution` key) |

**Selectable range:** `PreviewResolution.AUTO` plus every fixed preset from `P360`
(640 × 360) to `P4320` (7680 × 4320):

`P360`, `P480`, `P540`, `P720`, `P768`, `P900`, `P1080`, `P1440`, `P1600`, `P2160`, `P2880`, `P4320`.

**Validation rules:**

- `AUTO` must not define width or height; it lets the platform choose (Web omits the
  resolution constraints, Android/iOS/JVM keep their defaults).
- Fixed presets must define both width and height, with positive even dimensions, landscape
  orientation (`width >= height`) and dimensions inside 640 × 360 .. 7680 × 4320.
- `CameraStartConfig` rejects invalid resolutions, and persisted values are parsed by enum
  name; a missing, unknown or corrupted stored value falls back to the default
  `PreviewResolution.DEFAULT`, which is `PreviewResolution.RECOMMENDED` (`P720`, 1280 × 720, HD).
- All platforms treat the preset as a target/ideal size and fall back to the closest supported
  size when an exact match is unavailable: Android uses CameraX `ResolutionStrategy`
  (`CLOSEST_HIGHER_THEN_LOWER`), iOS picks the nearest supported `AVCaptureSession` preset,
  Desktop requests the frame size from OpenCV and Web uses `getUserMedia` ideal width/height.
  Resolution changes never fail the session just because a device lacks the exact size.

```kotlin
@Composable
fun CameraControls(cameraScope: CameraPreviewScope) {
    val torch = rememberTorchController(cameraScope.controller)
    val torchState = rememberTorchState(torch)

    val zoom = rememberZoomController(cameraScope.controller)
    val zoomState = rememberZoomState(zoom)

    val exposure = rememberExposureController(cameraScope.controller)
    val exposureState = rememberExposureState(exposure)

   Button(
        onClick = torch::toggle,
        enabled = torchState != TorchState.Unavailable
    ) {
        Text("Torch: $torchState")
    }

    Slider(
        value = zoomState.linearZoom,
        enabled = zoomState.isAvailable,
        onValueChange = zoom::setLinearZoom
    )

    // Exposure compensation is expressed in EV; 0 EV means no compensation.
    Slider(
        value = exposureState.linearExposure,
        enabled = exposureState.isAvailable,
        onValueChange = exposure::setLinearExposure
    )
}
```

All controllers follow the preview lifecycle. When the preview stops or the camera lacks the capability, the state becomes `Unavailable` and calls are ignored.

### Low-level preview API

If you only need raw preview:

```kotlin
@Composable
fun RawPreview() {
    val controller = rememberCameraPreviewController()

    LaunchedEffect(controller) {
        controller.start(CameraStartConfig())
    }

    CameraPreviewContent(
        controller = controller,
        modifier = Modifier.fillMaxSize()
    )
}
```

## Platform Setup

Android (`AndroidManifest.xml`):

```xml
<uses-permission android:name="android.permission.CAMERA" />
<uses-feature android:name="android.hardware.camera" android:required="false" />
<uses-feature android:name="android.hardware.camera.autofocus" android:required="false" />
```

iOS (`Info.plist`):

```xml
<key>NSCameraUsageDescription</key>
<string>Camera is required for preview</string>
```

## Notes

- **Desktop preview:** Uses JavaCV (`OpenCVFrameGrabber`). `BACK` prefers the first camera, `FRONT` prefers the second and falls back to any available camera. Zoom is applied digitally to preview frames.
- **Desktop torch:** Works only when the OpenCV backend exposes torch control (e.g. macOS AVFoundation). On Windows/Linux it stays `Unavailable`.
- **Desktop exposure:** Not supported. OpenCV frame grabbers expose manual exposure in backend-specific units rather than EV compensation, so the controller stays `Unavailable`.
- **Web preview:** Video mode by default. Place UI outside the preview area. Use `CameraPreviewCanvasContent` on wasmJs for overlay UI..
- **Web zoom:** Uses MediaStream Image Capture zoom track constraints. Support varies by browser and camera. Zoom adjustment preserves the track's other constraints so the camera stream stays alive.
- **Web torch:** Uses the track’s torch constraint for constant flashlight only (not photo flash). Unavailable if the capability is missing.
- **Web exposure:** Uses the track’s `exposureCompensation` constraint (in EV). Support varies by browser and camera (mainly Chromium on Android); it stays `Unavailable` when the capability is missing. Other track constraints (zoom, torch, resolution) are preserved.


## Web Camera Test Steps (Edge Remote Debugging)

> For KMPCamera Web target

### Prerequisites

1. Enable **USB Debugging** on Android.
2. Connect phone & PC via USB data cable, allow debugging on the device.
3. Prepare Edge on both sides.

### steps

1. Open `edge://inspect/#devices` on PC Edge, enable `Discover USB devices`.
2. Open the target camera page in mobile Edge.
3. Find the page entry:
   - Click `inspect` to launch DevTools.
   - Use `inspect fallback` if version mismatch causes failure.
4. Verify camera flow: permission prompt, preview, capture, JS logs in Console.
5. (Optional) Configure `Port forwarding` to test local [localhost](https://localhost) service.

### Notes

- Camera requires HTTPS or [localhost](https://localhost).
- Flash / rear camera may have browser-specific limitations.
- The version warning can be ignored if inspect works normally.

