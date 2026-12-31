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
- **Web preview:** Video mode by default. Place UI outside the preview area. Use `CameraPreviewCanvasContent` on wasmJs for overlay UI..
- **Web zoom:** Uses MediaStream Image Capture zoom track constraints. Support varies by browser and camera. Zoom adjustment preserves the track's other constraints and throttles/coalesces commands so the camera stream stays alive while dragging the slider.
- **Web torch:** Uses the track’s torch constraint for constant flashlight only (not photo flash). Unavailable if the capability is missing.
