# KMP Camera

A Kotlin Multiplatform camera library. Provides a unified API for camera functionality on **Android**, **iOS**, **Desktop** and **Web**.

## Platform Support

| Platform | Engine | Preview | Torch | Zoom |
|---|---|---|---|---|
| Android | CameraX | ✅ | ✅ | ✅ |
| iOS | AVFoundation | ✅ | ✅ | ✅ |
| Desktop | JavaCV (OpenCV) | ✅ | ⚠️ | ✅ |
| Web | Media Capture API | ✅ | ⚠️ | ⚠️ |

> ⚠️: Depending on the camera backend, this may not be available.

## Quick Start

### 1. Camera preview with permission

```kotlin
@Composable
fun CameraScreen() {
    // The interceptor can automatically process permission requests.
    CameraPermissionInterceptor(
        checkingContent = { Text("Checking camera...") },
        deniedContent = { Text("Camera permission denied") },
        unSupportedContent = { Text("Camera not supported") },
        grantedContent = {
            val camera = rememberCameraPreviewScope()
            CameraPreviewScreen(
                scope = camera,
                modifier = Modifier.fillMaxSize()
            )
        }
    )
}
```

`rememberCameraPreviewScope` owns the camera session. Use `camera.start()`, `camera.stop()` and `camera.setLens(CameraLens.FRONT)` to control it.

### 2. Torch and zoom

```kotlin
@Composable
fun CameraControls(camera: CameraPreviewScope) {
    val torch = rememberTorchController(camera.controller)
    val torchState = rememberTorchState(torch)

    val zoom = rememberZoomController(camera.controller)
    val zoomState = rememberZoomState(zoom)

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
}
```

Both controllers follow the preview lifecycle. When the preview stops or the camera has no torch/zoom, the state becomes `Unavailable` and calls are ignored.

### 3. Low-level preview API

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
- **Web preview:** Video mode is the default. Keep UI outside the preview area (see `app/shared/src/ui/CameraScreen.kt`). If you need UI on top of the preview, use `CameraPreviewCanvasContent` on wasmJs.
- **Web zoom:** Implemented with the MediaStream Image Capture `zoom` track constraint (`MediaStreamTrack.getCapabilities()`, `getSettings()` and `applyConstraints({ advanced: [{ zoom }] })`), not with an `ImageCapture` object. Support depends on the browser and camera: Chromium-based browsers expose it on some desktop, ChromeOS and USB cameras, while Firefox, Safari and many built-in mobile cameras do not report a `zoom` capability, in which case `ZoomState` stays `Unavailable` (keep zoom UI disabled via `isAvailable`). Pan/tilt/zoom devices may require the `panTiltZoom` camera permission. Because `applyConstraints()` replaces the track's whole constraint set, the controller preserves the existing resolution/frameRate and other advanced constraints and serializes/coalesces zoom requests, so changing zoom does not restart the camera or drop the stream.
- **Web torch:** Implemented with the MediaStream Image Capture `torch` track constraint (`MediaStreamTrack.getCapabilities().torch` / `applyConstraints({ advanced: [{ torch }] })`). It controls the continuous flashlight only; flash-for-still-photo is not involved. Browsers and cameras that do not report a controllable `torch` capability stay `Unavailable`, and torch changes preserve the track's other constraints the same way as zoom.
