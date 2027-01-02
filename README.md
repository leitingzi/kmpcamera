# KMP Camera

A Kotlin Multiplatform camera library. Provides a unified API for camera functionality on **Android**, **iOS**, **Desktop** and **Web**.

## Camera Engines

| Platform | Engine | Requirements |
|---|---|---|
| Android | CameraX | Android 7.0+  |
| iOS | AVFoundation | iOS 15+  |
| Desktop | JavaCV / OpenCV | JDK 17+ |
| Web | Web Media API | Modern Browser |

> Modern browsers supporting WebAssembly GC (WasmGC) and Media Capture API, including Chrome 119+, Edge 119+, Firefox 120+, and Safari 18.2+. Requires HTTPS or localhost.

## Platform Support

| Feature | Android | iOS | Desktop | Web |
|---|---|---|---|---|
| **Camera** | | | | |
| Camera Enumeration | ✅ | ✅ | ✅ | ✅ |
| Camera Switch | ✅| ✅| ✅| ✅|
| Multi-Camera Lens | ✅ | ✅ | ❌ | ❌ |
| **Preview** | | | | |
| Camera Preview | ✅ | ✅ | ✅ | ✅ |
| Resolution | ✅ | ✅ | ✅ | ✅ |
| Frame Rate | ✅ | ✅ | ✅ | ✅ |
| Aspect Ratio | ✅ | ✅ | ✅ | ✅ |
| Preview Scale | ✅ | ✅ | ✅ | ✅ |
| Preview Mirror | ✅ | ✅ | ✅ | ✅ |
| Preview Rotation | ✅ | ✅ | ✅ | ✅ |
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
| Audio Recording | ✅ | ✅ | ✅ | ✅ |
| Frame Analysis | ✅ | ✅ | ✅ | 🟡 |
| Raw Frame Access | ✅ | ✅ | ✅ | 🟡 |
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
2. **permission**: Multi-permission handling (`Permission`, `PermissionInterceptor`, `CameraPermissionInterceptor`).
3. **controls**: Camera controls: zoom, torch, flash, focus/metering and exposure.
4. **capture**: Photo capture (standard / high-resolution) with memory / device storage policy.
5. **record**: Video recording with optional microphone audio (`RecordController`, `rememberRecordController`).
6. **storage**: Save captured photos and persist camera settings.
7. **analysis**: Preview frame analysis (grayscale and raw RGBA frames, multiple analyzers, FPS, brightness).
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
<uses-permission android:name="android.permission.RECORD_AUDIO" />
<uses-feature android:name="android.hardware.camera" android:required="false" />
<uses-feature android:name="android.hardware.camera.autofocus" android:required="false" />
<uses-feature android:name="android.hardware.microphone" android:required="false" />
```

`RECORD_AUDIO` is a dangerous permission: request it at runtime before recording with audio. If it is not granted, recordings fall back to video-only (`RecordState.isRecordingAudio` stays `false`).

iOS (`Info.plist`):

```xml
<key>NSCameraUsageDescription</key>
<string>The app requires access to the camera for functions such as taking photos and recording.</string>
<key>NSMicrophoneUsageDescription</key>
<string>The app requires access to the microphone to record audio with videos.</string>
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

`PermissionInterceptor` uses the same interceptor style with a `Permission` enum, and accepts a
list of permissions that are requested at once:

```kotlin
@Composable
fun CameraScreen() {
    PermissionInterceptor(
        permissions = listOf(Permission.Camera, Permission.Microphone),
        checkingContent = { Text("Checking permissions...") },
        deniedContent = { Text("Permissions denied.") },
        unSupportedContent = { Text("Permission not supported.") },
        grantedContent = { CameraPreviewScreen() },
    )
}
```

Available values: `Camera`, `Microphone`, `PhotoLibrary`, `Location`, `Notifications`. A permission
with no runtime equivalent on the current platform is reported as `PermissionStatus.Unsupported`
and does not block the other requests. Use the state overload to inspect individual results:

```kotlin
PermissionInterceptor(permissions = listOf(Permission.Camera, Permission.Microphone)) { state ->
    Text("${state.state}, denied=${state.denied}, unsupported=${state.unsupported}")
}
```

`rememberPermissionsState(permissions)` exposes the same `PermissionsState` when no
interceptor layout is needed.

### 4. Preview Appearance

`CameraStartConfig` and `CameraSettings` expose three preview appearance options:

- `previewAspectRatio`: `Auto` (fill available space), `4:3`, `16:9`, `1:1`, `3:4` or `9:16`. A fixed ratio centers a viewport of that ratio inside the preview area. Quarter turns of rotation swap the viewport ratio.
- `previewScale`: `Fill` (default, crop to cover the viewport) or `Fit` (letterbox to show the complete frame).
- `previewRotation`: `0°` (default), `90°`, `180°` or `270°` clockwise. Quarter turns swap the layout dimensions so the rotated image fills the viewport.

They can be changed at runtime through `CameraPreviewScope` (`setPreviewAspectRatio`, `setPreviewScale`, `setPreviewRotation`) or persisted with `CameraSettingsStore` (`setPreviewAspectRatio`, `setPreviewScale`, `setPreviewRotation`). Scale and rotation update the preview without restarting the camera; aspect ratio may restart it to let the backend pick a matching stream configuration.

```kotlin
@Composable
fun CameraPreviewScale() {
    val scope = rememberCameraPreviewScope(
        startConfig = CameraStartConfig(
            lens = CameraLens.BACK,
            previewAspectRatio = PreviewAspectRatio.RATIO_16_9,
            previewScale = PreviewScale.FIT,
            previewRotation = PreviewRotation.DEGREES_90,
        ),
    )

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    Button(onClick = { scope.setPreviewScale(PreviewScale.FILL) }) {
        Text("Fill preview")
    }
}
```

### 5. Camera Enumeration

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

### 6. Multi-Camera Lens

On devices with several physical lenses, `CameraDeviceInfo.lenses` lists the physical lenses of
each enumerated camera (ultra-wide, wide, telephoto). Pass `CameraLensInfo.id` to
`CameraStartConfig.physicalLensId`, or call `CameraPreviewScope.setPhysicalLens(lens)` /
`setCamera(device, lens)` to switch the preview to that physical lens. Selecting a physical lens
is available on Android (Camera2 logical multi-camera on Android 9+) and iOS (constituent devices
of virtual cameras); Desktop and Web return an empty `lenses` list and ignore `physicalLensId`.

```kotlin
@Composable
fun MultiCameraLensPicker() {
    val enumerator = rememberCameraEnumerator()
    val scope = rememberCameraPreviewScope()
    var cameras by remember { mutableStateOf(emptyList<CameraDeviceInfo>()) }

    LaunchedEffect(enumerator) {
        cameras = enumerator.enumerate()
    }

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    cameras.filter { it.lenses.isNotEmpty() }.forEach { camera ->
        camera.lenses.forEach { lens ->
            Button(onClick = { scope.setCamera(camera, lens) }) {
                Text("${camera.displayName} · ${lens.displayName} (${lens.type})")
            }
        }
    }
}
```

### 7. Camera Control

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

### 8. Capture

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

### 9. Frame Analysis

Use `rememberFrameAnalysisController()` to analyze preview frames. Each frame is converted to a grayscale luminance buffer (`CameraFrame`) and delivered to the registered `FrameAnalyzer`s; `FrameAnalysisState` keeps frame count, measured FPS and brightness metadata in sync.

#### Multiple analyzers

Register any number of luminance analyzers with `addAnalyzer` / `removeAnalyzer` (`setAnalyzer` replaces all luminance analyzers with a single one or clears them when passed `null`). A Compose overload also accepts analyzer lists directly:

```kotlin
@Composable
fun CameraAnalysis() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val analyzers = remember {
        listOf(
            FrameAnalyzer { frame -> /* brightness meter */ },
            FrameAnalyzer { frame -> /* motion detector */ },
        )
    }
    val analysisController = rememberFrameAnalysisController(
        previewController = scope.controller,
        analyzers = analyzers,
    )
    val analysisState = rememberFrameAnalysisState(analysisController)

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    analysisState.lastFrame?.let { frame ->
        Text("FPS: ${analysisState.fps}, brightness: ${frame.averageLuminance}")
    }
}
```

#### Raw frame access

Register a `RawFrameAnalyzer` with `addRawFrameAnalyzer` / `removeRawFrameAnalyzer` to receive packed RGBA_8888 pixels (`RawCameraFrame.rgba`, 4 bytes per pixel in row-major `R, G, B, A` order) alongside the grayscale frame for the same capture. Raw RGBA extraction only runs while at least one raw analyzer is registered.

```kotlin
@Composable
fun CameraRawFrames() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val analysisController = rememberFrameAnalysisController(scope.controller)

    DisposableEffect(analysisController) {
        val analyzer = RawFrameAnalyzer { raw ->
            // raw.width x raw.height RGBA pixels; raw.rgba.size == raw.width * raw.height * 4
        }
        analysisController.addRawFrameAnalyzer(analyzer)
        onDispose { analysisController.removeRawFrameAnalyzer(analyzer) }
    }

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())
}
```

Raw frames share the platform analysis stream resolution and metadata (width, height, rotation, timestamp, FPS) with grayscale frames: Android CameraX `ImageAnalysis` at up to 640x480 (`OUTPUT_IMAGE_FORMAT_RGBA_8888`), iOS `AVCaptureVideoDataOutput` downscaled to a 640px longest side, Desktop preview frames (`BufferedImage`), and Web canvas sampling capped at 15 fps with a 480px longest side. The original single-analyzer Compose helper still works:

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

### 10. Video Recording (with optional audio)

Use `rememberRecordController()` to record videos from the bound preview session. Set `audioEnabled` or call `recordController.setAudioEnabled(...)` / `recordController.toggleAudio()` to include microphone audio. The setting is applied when the next recording starts; toggling during an active recording affects the following one. `RecordState.isAudioSupported` reports whether the platform/device can capture audio, `isAudioEnabled` is the current switch, and `isRecordingAudio` is true only while the running recording actually contains audio. If the microphone is missing, microphone permission is denied, or the browser rejects audio capture, recording falls back to video-only.

```kotlin
@Composable
fun CameraRecord() {
    val scope = rememberCameraPreviewScope(startConfig = CameraStartConfig(lens = CameraLens.BACK))
    val recordController = rememberRecordController(
        previewController = scope.controller,
        audioEnabled = false,
    )
    val recordState = rememberRecordState(recordController)

    CameraPreviewScreen(scope = scope, modifier = Modifier.fillMaxSize())

    Switch(
        checked = recordState.isAudioEnabled,
        onCheckedChange = recordController::setAudioEnabled,
        enabled = recordState.isAudioSupported,
    )
    Button(
        onClick = { recordController.startRecording() },
        enabled = recordState.isAvailable && !recordState.isRecording,
    ) {
        Text("Record")
    }
    Button(
        onClick = { recordController.stopRecording() },
        enabled = recordState.isRecording,
    ) {
        Text("Stop")
    }

    recordState.lastVideo?.let { video ->
        Text("Saved ${video.width}x${video.height}, ${video.durationMs} ms, audio=${recordState.isRecordingAudio}")
    }
}
```

Platform notes:

- **Android**: CameraX `PendingRecording.withAudioEnabled()`, muxed into the MP4 output. Requires the `RECORD_AUDIO` manifest permission and runtime grant.
- **iOS**: `AVCaptureMovieFileOutput` with an `AVCaptureDeviceInput` microphone added to the `AVCaptureSession`. Requires `NSMicrophoneUsageDescription` and microphone authorization.
- **Desktop (JVM)**: JavaSound `TargetDataLine` captures 16-bit mono PCM and feeds AAC audio to `FFmpegFrameRecorder` alongside the video. No extra permissions are needed; a missing or busy microphone falls back to video-only.
- **Web**: `navigator.mediaDevices.getUserMedia({ audio: true })` captures the microphone track, which is merged into the canvas stream passed to `MediaRecorder`. The browser prompts for microphone permission; use HTTPS or localhost.

## Notes

- Enumeration: Android: Camera2 IDs + CameraX; iOS: `AVCaptureDevice.uniqueID`; Desktop: OpenCV indices; Web: `deviceId`, no labels before permission.
- Multi-camera lens: Android exposes Camera2 physical camera IDs on logical multi-cameras (Android 9+, `physicalCameraId` applied to all CameraX use cases) and classifies lenses by diagonal field of view; iOS lists the constituent devices of virtual dual/triple cameras and opens the requested physical device; Desktop and Web return no lenses and ignore `physicalLensId`.
- Focus/metering: Supported on Android & iOS (normalized 0–1); unavailable on Desktop & Web.
- Desktop: JavaCV preview, digital zoom; torch limited to some backends; no EV compensation, partial exposure / WB temp support.
- Manual focus: Unified 0 (near) – 1 (far); mapped per platform; no tap-to-focus on JVM/Web.
- Manual exposure / ISO / WB: Managed by `ExposureController`; no-op if unsupported.
- Flash vs torch: Flash = photo flash; torch = continuous light; Web flash partial, Desktop no photo flash.
- Web: Video preview by default; zoom / torch / EV depend on browser; frame analysis via downscaled canvas.
- Preview aspect / scale / rotation: Aspect ratio constrains the viewport and maps to camera constraints where supported (CameraX `AspectRatioStrategy`, Web `getUserMedia` `aspectRatio`, iOS 4:3/16:9 preset family, JVM frame size); scale = Fill/cover or Fit/contain; rotation = 0°/90°/180°/270° clockwise with swapped layout for quarter turns.
- Frame analysis: Android `ImageAnalysis`, iOS video output, Desktop reuse preview, Web canvas sampling. Multiple luminance analyzers can be registered with `addAnalyzer` / `removeAnalyzer`; each analyzer call is isolated.
- Raw frame access: Android CameraX `ImageAnalysis` RGBA_8888 output, iOS BGRA pixel buffer converted to packed RGBA, Desktop `BufferedImage` converted to packed RGBA, Web canvas `ImageData` (partial: sampled ≤15 fps and downscaled to ≤480px). Raw frames are emitted at the analysis stream resolution.
- High-res capture: Request platform’s largest photo, raise JPEG quality; Desktop scales preview + analysis together.
- Audio recording: Android CameraX `withAudioEnabled` (`RECORD_AUDIO` runtime permission), iOS `AVCaptureMovieFileOutput` + microphone input (`NSMicrophoneUsageDescription`), Desktop JavaSound PCM encoded as AAC in MP4, Web `getUserMedia` audio track merged into `MediaRecorder`. The switch applies to the next recording; a missing microphone or denied permission falls back to video-only and leaves `RecordState.isRecordingAudio` false.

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

