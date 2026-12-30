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

## Project Status

<text>Work in Progress (WIP)</text>

The API and platform implementations are still under development. API design, platform compatibility, and feature coverage may change as the project evolves.





