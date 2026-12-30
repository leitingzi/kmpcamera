## Project Description

A **Kotlin Multiplatform (KMP) Camera API** (WIP)

This project aims to provide a unified, cross-platform camera API built with [Kotlin Multiplatform](https://kotlinlang.org/multiplatform/) and powered by the [Kotlin Toolchain](https://kotlin-toolchain.org/latest/).

It provides a consistent API for camera access and preview across multiple platforms, while leveraging each platform's native camera capabilities.

The goal is to simplify cross-platform camera development by reducing platform-specific implementation details and offering a shared programming interface.

## Supported Platforms

| Platform | Implementation |
|---|---|
| Android | [CameraX Compose](https://developer.android.google.cn/media/camera/camerax/compose) |
| iOS | [AVFoundation](https://developer.apple.com/av-foundation/) |
| Desktop | [Webcam Capture API](https://github.com/sarxos/webcam-capture) |
| Web | [Media Capture and Streams API](https://developer.mozilla.org/en-US/docs/Web/API/Media_Capture_and_Streams_API) |

## Implementation

Each platform uses its native camera framework or API to handle camera operations:

- **Android:** Uses CameraX to access camera devices and provide camera preview.
- **iOS:** Uses AVFoundation to manage camera devices, capture sessions, and preview output.
- **Desktop:** Uses Webcam Capture API to access connected webcams.
- **Web:** Uses the Media Capture API (`getUserMedia`) to access cameras through the browser.

Platform-specific implementations are encapsulated behind a shared Kotlin API, allowing common code to interact with camera functionality without directly depending on platform-specific APIs.

## Quick Tutorial

### 1. Camera Preview
Use `rememberCameraPreviewScope` to create the camera session (it owns the `CameraPreviewViewModel` and the platform `CameraPreviewController`), and `CameraPreviewScreen` to display the preview.

```kotlin
@Composable
fun CameraPreview() {
    val camera = rememberCameraPreviewScope(
        startConfig = remember { CameraStartConfig() }
    )

    CameraPreviewScreen(
        scope = camera,
        modifier = Modifier.fillMaxSize()
    )
}
```

### 2. Camera Permission
Use `CameraPermissionInterceptor` to handle camera permission checks and requests before displaying the camera preview.

```kotlin
@Composable
fun CameraScreen() {
    CameraPermissionInterceptor(
        modifier = Modifier.fillMaxSize(),
        checkingContent = { Text("Checking Camera Permission") },
        deniedContent = { Text("No Camera Permission") },
        grantedContent = { CameraPreview() },
        unSupportedContent = { Text("Camera UnSupported") }
    )
}
```

CameraPermissionInterceptor automatically handles the camera permission flow and displays the corresponding content based on the current state.

### 3. Torch Control
Use `TorchController` to turn the flash unit on/off while the preview is running. It must share the same `CameraPreviewController` with the preview, which `camera.controller` provides:

```kotlin
@Composable
fun CameraPreview() {
    val camera = rememberCameraPreviewScope()
    val torchController = rememberTorchController(camera.controller)
    val torchState = rememberTorchState(torchController)

    Button(
        onClick = { torchController.toggle() },
        enabled = torchState != TorchState.Unavailable
    ) {
        Text("Torch: $torchState")
    }

    CameraPreviewScreen(scope = camera)
}
```

`TorchState` is `Off`, `On` or `Unavailable`. It follows the bound camera: when the preview stops or the device has no flash unit, the state becomes `Unavailable` and `setTorch`/`toggle` are no-ops.

| Platform | Torch support |
|---|---|
| Android | CameraX `CameraControl.enableTorch` |
| iOS | AVFoundation `AVCaptureDevice.torchMode` |
| Desktop | Unavailable (Webcam Capture API has no flash control) |
| Web | Unavailable (browser `torch` constraint is not broadly supported) |

### Low-level API

Provides a platform-specific bridge for camera preview, allowing the UI layer to display camera content through a unified API.

```kotlin
@Composable
fun CameraScreen() {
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

#### Platform Permission Request
Add permissions to the Android `AndroidManifest.xml` file

```xml
<uses-permission android:name="android.permission.CAMERA" />
<uses-feature android:name="android.hardware.camera" android:required="false" />
<uses-feature android:name="android.hardware.camera.autofocus" android:required="false" />
```

Add permissions to the IOS `info.plist` file

```xml
<key>NSCameraUsageDescription</key>
<string>Camera required for taking photos/scanning codes</string>
```

## Project Status

<text>Work in Progress (WIP)</text>

The API and platform implementations are still under development. API design, platform compatibility, and feature coverage may change as the project evolves.

## Notes

- **Web preview:** Video mode is the default (`CameraPreviewContent`), rendered directly by the browser. It sits on top of the Compose canvas, so keep buttons/text outside the preview area (see `app/shared/src/ui/CameraScreen.kt`). If you want UI floating over the preview, use `CameraPreviewCanvasContent` in `wasmJs`.
- **Mobile Web:** Canvas mode can disconnect after a while when high-resolution frames are converted too fast. Lower `previewFps` (e.g. `CameraStartConfig(previewFps = 15..24)`) or use Video mode instead.





