# KMP Camera

A Kotlin Multiplatform camera library. Provides a unified API for camera functionality on **Android**, **iOS**, **Desktop** and **Web**.

## Camera Engines

| Platform | Target | Engine | Implementation | Requirements |
|---|---|---|---|---|
| Android | Android | CameraX | Kotlin | Android 7.0+  |
| iOS | iosArm64 / iosSimulatorArm64 | AVFoundation | Kotlin/Native | iOS 15+  |
| Desktop | JVM| JavaCV / OpenCV | Kotlin/JVM | JDK 17+ |
| Web | WasmJs / Js| Web Media API | Kotlin/Wasm + JavaScript | Modern Browser |

> Modern browsers supporting WebAssembly GC (WasmGC) and Media Capture API, including Chrome 119+, Edge 119+, Firefox 120+, and Safari 18.2+. Requires HTTPS or localhost.

## Platform Support

| Feature | Android | iOS | Desktop | Web |
|---|---|---|---|---|
| **Camera** | | | | |
| Camera Enumeration | ✅ | ✅ | ✅ | ✅ |
| Camera Switch | ✅| ✅| ✅| ✅|
| **Preview** | | | | |
| Camera Preview | ✅ | ✅ | ✅ | ✅ |
| Resolution | ✅ | ✅ | ✅ | ✅ |
| Frame Rate | ✅ | ✅ | ✅ | ✅ |
| Aspect Ratio | 📝 | 📝 | 📝 | 📝 |
| Preview Scale | 📝 | 📝 | 📝 | 📝 |
| Preview Mirror | ✅ | ✅ | ✅ | ✅ |
| Preview Rotation | 📝 | 📝 | 📝 | 📝 |
| **Controls** | | | | |
| Torch | ✅ | ✅ | 🟡 | 🟡 |
| Zoom | ✅ | ✅ | 🟡 | 🟡 |
| Exposure | ✅ | ✅ | 🟡 | 🟡 |
| Focus & Metering | ✅ | ✅ | ❌ | ❌ |
| Manual Focus | ✅ | ✅ | 🟡 | 🟡 |
| Manual Exposure | ✅ | ✅ | 🟡 | 🟡 |
| ISO | ✅ | ✅ | ❌ | 🟡 |
| White Balance | 🟡 | ✅ | 🟡 | 🟡 |
| Flash | ✅ | ✅ | ❌ | 🟡 |
| **Output** | | | | |
| Capture | ✅ | ✅ | ✅ | ✅ |
| High-res Capture | ✅ | ✅ | 🟡 | 🟡 |
| Video Recording | ✅ | ✅ | ✅ | ✅ |
| Audio Recording | 📝 | 📝 | 📝 | 📝 |
| Frame Analysis | ✅ | ✅ | ✅ | 🟡 |
| Raw Frame Access | 📝 | 📝 | 📝 | 📝 |
| Storage | ✅ | ✅ | ✅ | 🟡 |

> ✅: Supported.  
> 🟡: Partially supported or hardware / driver / browser dependent.  
> 📝: Planned.  
> ❌: Not supported by the current backend.  

## Quick Start

### 1. Add dependencies

```toml
[versions]
kmpcamera = "x.x.x"

[libraries]
kmpcamera-core = { module = "io.github.leitingzi:kmpcamera-core", version.ref = "kmpcamera" }
kmpcamera-permission = { module = "io.github.leitingzi:kmpcamera-permission", version.ref = "kmpcamera" }
kmpcamera-controls = { module = "io.github.leitingzi:kmpcamera-controls", version.ref = "kmpcamera" }
kmpcamera-capture = { module = "io.github.leitingzi:kmpcamera-capture", version.ref = "kmpcamera" }
kmpcamera-record = { module = "io.github.leitingzi:kmpcamera-record", version.ref = "kmpcamera" }
kmpcamera-storage = { module = "io.github.leitingzi:kmpcamera-storage", version.ref = "kmpcamera" }
kmpcamera-analysis = { module = "io.github.leitingzi:kmpcamera-analysis", version.ref = "kmpcamera" }
kmpcamera-logger = { module = "io.github.leitingzi:kmpcamera-logger", version.ref = "kmpcamera" }

[bundles]
kmpcamera-all = [
    "kmpcamera-core",
    "kmpcamera-permission",
    "kmpcamera-controls",
    "kmpcamera-capture",
    "kmpcamera-record",
    "kmpcamera-storage",
    "kmpcamera-analysis",
    "kmpcamera-logger",
]
```

#### Module Description

1. **core**: Unified camera API and platform preview engines (`CameraPreviewScreen`, `CameraPreviewController`, `CameraEnumerator`).
2. **permission**: Camera permission handling (`CameraPermissionInterceptor`).
3. **controls**: Camera controls: zoom, torch, flash, focus/metering and exposure.
4. **capture**: Photo capture (standard / high-resolution) with memory / device storage policy.
5. **record**: Video recording (planned).
6. **storage**: Save captured photos and persist camera settings.
7. **analysis**: Preview frame analysis (grayscale frames, FPS, brightness).
8. **logger**: Internal cross-platform logging.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kmpcamera.core)
            implementation(libs.kmpcamera.permission)
            implementation(libs.kmpcamera.controls)
            implementation(libs.kmpcamera.capture)
            implementation(libs.kmpcamera.record)
            implementation(libs.kmpcamera.storage)
            implementation(libs.kmpcamera.analysis)
            
            // use bundles
            implementation(libs.kmpcamera.all)
        }
    }
}
```

Use bundles

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation(libs.kmpcamera.all)
        }
    }
}
```

If you use Kotlin Toolchain.

```yaml
dependencies:
  - libs.kmpcamera.core
  - libs.kmpcamera.permission
  - libs.kmpcamera.controls
  - libs.kmpcamera.capture
  - libs.kmpcamera.record
  - libs.kmpcamera.storage
  - libs.kmpcamera.analysis
  - libs.kmpcamera.logger
```

### 2. Platform Settings

Android (`AndroidManifest.xml`):

```xml
<uses-permission android:name="android.permission.CAMERA" />
<uses-feature android:name="android.hardware.camera" android:required="false" />
<uses-feature android:name="android.hardware.camera.autofocus" android:required="false" />
```

iOS (`Info.plist`):

```xml
<key>NSCameraUsageDescription</key>
<string>The app requires access to the camera for functions such as taking photos and recording.</string>
<key>NSPhotoLibraryAddUsageDescription</key>
<string>Allows saving captured photos to your photo library.</string>
```

### 3. Camera Preview

Use the `CameraPreviewScreen` to display the camera preview feed.
You can also use the `CameraPermissionInterceptor` to automatically handle camera permissions.

```kotlin
@Composable
fun CameraScreen() {
    CameraPermissionInterceptor(
        checkingContent = { Text("Checking camera...") },
        deniedContent = { Text("Camera permission denied.") },
        unSupportedContent = { Text("Camera not supported.") },
        grantedContent = { CameraPreviewScreen() },
    )
}
```

### 4. Camera Enumeration

Use `rememberCameraEnumerator()` to list the camera devices available on the current platform.
Each `CameraDeviceInfo` carries a platform `id`, a `displayName`, and an optional `lens` (null when
the platform does not report a facing direction). Pass the `id` to `CameraStartConfig.cameraId` or
call `CameraPreviewScope.setCamera(device)` to open that exact camera; `setLens()` and
`setCameraId(null)` return to lens-based selection.

```kotlin
@Composable
fun CameraDevicePicker() {
    val enumerator = rememberCameraEnumerator()
    var cameras by remember { mutableStateOf(emptyList<CameraDeviceInfo>()) }

    LaunchedEffect(enumerator) {
        cameras = enumerator.enumerate()
    }

    val scope = rememberCameraPreviewScope()
    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    cameras.forEach { camera ->
        Button(onClick = { scope.setCamera(camera) }) {
            Text("${camera.displayName} (${camera.id})")
        }
    }
}
```

### 5. Camera Control

Use `rememberZoomController()` to control camera zoom. The usage method for the other controllers is the same.

```kotlin
@Composable
fun CameraPreview() { 
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))

    val zoomController = rememberZoomController(previewController = scope.controller)
    val zoomState by zoomController.state.collectAsStateWithLifecycle()
    val zoomSliderState = rememberSliderState(value = zoomState.linearZoom, trackRange = 0f..1f)

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())
    
    Slider(
      state = zoomSliderState,
      onValueChange = { value ->
          zoomSliderState.value = value
          zoomController.setLinearZoom(linearZoom = value)
      },
    )
}
```

Use `rememberFocusMeteringController()` to focus and meter at a normalized preview point (`0f..1f`, top-left origin). `resetFocusAndMetering()` restores the default continuous auto configuration. When the bound camera does not support it, `state.isAvailable` is `false` and calls are ignored.

```kotlin
@Composable
fun CameraFocus() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val focusController = rememberFocusMeteringController(previewController = scope.controller)
    val focusState by rememberFocusMeteringState(focusController)

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    // Call from a tap gesture on the preview using normalized coordinates.
    Button(
        onClick = { focusController.focusAndMeterAt(x = 0.5f, y = 0.5f) },
        enabled = focusState.isAvailable,
    ) {
        Text("Focus & meter")
    }
}
```

### 6. Capture

Use `rememberCaptureController()` to take photos. `CaptureStoragePolicy` controls whether captured photos stay in memory only (`CaptureStorageMode.MemoryOnly`) or are also saved to the device (`CaptureStorageMode.Device`).

```kotlin
@Composable
fun CameraCapture() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val captureController = rememberCaptureController(
        previewController = scope.controller,
        storagePolicy = CaptureStoragePolicy(
            mode = CaptureStorageMode.Device,
            // AppInternal on all platforms, Gallery on Android/iOS/JVM,
            // SaveDialog or Download on Web.
            target = PhotoStorageTarget.AppInternal,
        ),
    )
    val captureState by captureController.state.collectAsStateWithLifecycle()
    val saveState = rememberPhotoSaveState(captureController)

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    Button(
        onClick = { captureController.capture() },
        enabled = captureState.isAvailable && !captureState.isCapturing,
    ) {
        Text("Capture")
    }

    captureState.lastPhoto?.let { photo ->
        Image(bitmap = photo.image, contentDescription = "Captured photo")
    }
    saveState.lastStoredPhoto?.let { photo ->
        Text("Saved: ${photo.uri ?: photo.fileName}")
    }
}
```

#### High-res Capture

`CaptureQuality.HighResolution` takes stills at the largest resolution the camera supports, independently of the preview resolution. Pass it to `rememberCaptureController`, or switch at runtime with `setCaptureQuality()` / `toggleHighRes()`. `CaptureState.isHighResSupported` reports whether the current backend can deliver larger stills, and `CaptureState.targetResolution` shows the size reported for the next capture (`null` when unknown). The selection is replayed whenever the camera rebinds.

```kotlin
@Composable
fun HighResCapture() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val captureController = rememberCaptureController(
        previewController = scope.controller,
        captureQuality = CaptureQuality.HighResolution,
    )
    val captureState = rememberCaptureState(captureController)

    Button(
        onClick = { captureController.toggleHighRes() },
        enabled = captureState.isHighResSupported,
    ) {
        Text("High-res: ${captureState.isHighResEnabled}, ${captureState.targetResolution?.displayName ?: "Auto"}")
    }
}
```

### 7. Frame Analysis

Use `rememberFrameAnalysisController()` to analyze preview frames. Each frame is converted to a grayscale luminance buffer (`CameraFrame`) and delivered to a `FrameAnalyzer`; `FrameAnalysisState` keeps frame count, measured FPS and brightness metadata in sync.

```kotlin
@Composable
fun CameraAnalysis() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val analysisController = rememberFrameAnalysisController(
        previewController = scope.controller,
        analyzer = FrameAnalyzer { frame ->
            // frame.width x frame.height grayscale luminance bytes (0..255)
            // frame.averageLuminance is normalized to 0f..1f
        },
    )
    val analysisState = rememberFrameAnalysisState(analysisController)

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    analysisState.lastFrame?.let { frame ->
        Text("FPS: ${analysisState.fps}, brightness: ${frame.averageLuminance}")
    }
}
```

## Notes

- **Camera enumeration:** Android uses Camera2 camera IDs (`CameraManager.cameraIdList`) and CameraX `Camera2Interop` for device selection; iOS uses `AVCaptureDevice.uniqueID`; Desktop probes OpenCV camera indices `0..4` (`BACK` prefers index 0, `FRONT` prefers index 1); Web uses `MediaDevices.enumerateDevices()` `deviceId` with exact device constraints. Web labels are empty until camera permission is granted, and placeholder entries with a blank `deviceId` are omitted. `CameraDeviceInfo.lens` is `null` when the platform cannot report a facing direction (external cameras, Web).
- **Focus & metering:** Android uses CameraX `FocusMeteringAction` (`FLAG_AF`/`FLAG_AE`/`FLAG_AWB`); iOS sets `focusPointOfInterest`/`exposurePointOfInterest` with auto focus/exposure modes. The normalized point is relative to the displayed preview (top-left origin); values are clamped to `0f..1f`. Desktop and Web stay `Unavailable` because JavaCV/OpenCV frame grabbers and browser Image Capture tracks do not expose focus/metering point control.
- **Desktop preview:** Uses JavaCV (`OpenCVFrameGrabber`). `BACK` prefers the first camera, `FRONT` prefers the second and falls back to any available camera. Zoom is applied digitally to preview frames.
- **Desktop torch:** Works only when the OpenCV backend exposes torch control (e.g. macOS AVFoundation). On Windows/Linux it stays `Unavailable`.
- **Desktop exposure:** EV compensation is not supported. OpenCV frame grabbers only expose backend-specific exposure units, so `exposureCompensation` stays `Unavailable`; manual exposure time and white balance temperature are available on backends that expose `CAP_PROP_EXPOSURE`/`CAP_PROP_WB_TEMPERATURE`.
- **Manual focus:** `FocusMeteringController.setLinearManualFocus()` takes `0f` (closest) to `1f` (farthest), with `state.manualFocusSupported` reporting availability; `resetManualFocus()` restores continuous AF. Android uses Camera2Interop `CONTROL_AF_MODE_OFF` + `LENS_FOCUS_DISTANCE` (diopters, range from `LENS_INFO_MINIMUM_FOCUS_DISTANCE`); iOS uses `setFocusModeLockedWithLensPosition` (lens position `0..1`); Web uses `focusMode: manual` + `focusDistance` constraints; JVM uses `CAP_PROP_AUTOFOCUS`/`CAP_PROP_FOCUS`, whose raw range is backend-specific (mapped over a typical `0..255` UVC range). Point-of-interest tap-to-focus remains unavailable on JVM/Web.
- **Manual exposure / ISO / white balance:** These live in `ExposureController` because iOS locks exposure duration and ISO in one call (`setExposureModeCustomWithDuration`) and white balance is the third 3A control. `setExposureTime(ms)`, `setIso()`, `setColorTemperature(kelvin)`, `setAutoExposure()` and `setAutoWhiteBalance()` are no-ops when `state.manualExposureSupported`, `state.isoSupported` or `state.whiteBalanceSupported` is `false`; normalized variants (`setLinearExposureTime`, `setLinearIso`, `setLinearWhiteBalance`) are provided for slider UIs. Android uses Camera2Interop (`CONTROL_AE_MODE_OFF`, `SENSOR_EXPOSURE_TIME`, `SENSOR_SENSITIVITY`, `COLOR_CORRECTION_GAINS`) and requires `MANUAL_SENSOR` capability; Kelvin is converted to RGB gains via an approximate Planckian locus. Web uses `exposureMode`/`exposureTime` (100 µs units), `iso`, `whiteBalanceMode`/`colorTemperature` constraints (mainly Chrome on Android). JVM has no working ISO control (`CAP_PROP_ISO_SPEED` is reserved in OpenCV), and exposes Kelvin only on backends with `CAP_PROP_WB_TEMPERATURE`.
- **Flash:** `TorchController.flashState` exposes the supported `FlashMode`s (`Off`/`On`/`Auto`) and `setFlashMode()`/`toggleFlash()` select the photo flash, while `setTorch()` still controls the continuous light. Android sets `ImageCapture.flashMode`; iOS records the mode in `CameraFlashModeStore` (core) which `lib/capture` applies to `AVCapturePhotoSettings`, validated against `AVCapturePhotoOutput.supportedFlashModes`; Web uses `ImageCapture.setOptions({ fillLightMode })` and only affects `takePhoto()` captures, so it is partial with the current canvas-based capture. Desktop has no photo flash control.
- **Web preview:** Video mode by default. Place UI outside the preview area. Use `CameraPreviewCanvasContent` on wasmJs for overlay UI.
- **Web zoom:** Uses MediaStream Image Capture zoom track constraints. Support varies by browser and camera. Zoom adjustment preserves the track's other constraints so the camera stream stays alive.
- **Web torch:** Uses the track’s torch constraint for constant flashlight only (not photo flash). Unavailable if the capability is missing.
- **Web exposure:** Uses the track’s `exposureCompensation` constraint (in EV). Support varies by browser and camera (mainly Chromium on Android); it stays `Unavailable` when the capability is missing. Other track constraints (zoom, torch, resolution) are preserved.
- **Frame analysis:** Android binds an `ImageAnalysis` use case (target 640×480, `KEEP_ONLY_LATEST`); iOS adds an `AVCaptureVideoDataOutput` in 32-bit BGRA; Desktop reuses the preview `BufferedImage` frames; Web samples the preview video onto a downscaled canvas (max 480 px, up to 15 fps). Analyzer callbacks run on a platform analysis thread (main thread on Web).
- **High-res capture:** Standard stills follow the preview / low-latency path; `CaptureQuality.HighResolution` requests the largest still the backend can deliver. Android rebuilds the CameraX `ImageCapture` use case with `CAPTURE_MODE_MAXIMIZE_QUALITY` and CameraX's default `HIGHEST_AVAILABLE_STRATEGY` (standard mode targets the preview preset; `AUTO` leaves the choice to CameraX), and exposes the bound size through `ImageCapture.resolutionInfo`. iOS switches the session to `AVCaptureSessionPresetPhoto` and restores the preview preset when disabled. Web uses MediaStream Image Capture `getPhotoCapabilities()` + `takePhoto({ imageWidth, imageHeight })` and mirrors the resulting bitmap on a canvas; browsers without `ImageCapture` fall back to a video frame. Desktop has no separate still stream, so it asks the OpenCV grabber for the largest accepted `CAP_PROP_FRAME_WIDTH`/`CAP_PROP_FRAME_HEIGHT` (3840×2160 → 1280×720), which also enlarges preview/analysis frames and depends on the driver. High-res mode additionally raises JPEG encoding quality (95→100 on Android, 0.75→0.95 on Desktop, 0.92→0.95 on Web) and may take longer to capture.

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

