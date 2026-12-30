package org.example.kmpcamera

import platform.AVFoundation.*

object CameraPermissionHandler {

    fun requestPermission(onResult: (Boolean) -> Unit) {
        when (AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo)) {
            AVAuthorizationStatusAuthorized -> onResult(true)

            AVAuthorizationStatusNotDetermined -> {
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { granted ->
                    onResult(granted)
                }
            }

            AVAuthorizationStatusDenied, AVAuthorizationStatusRestricted -> onResult(false)

            else -> onResult(false)
        }
    }

    fun hasPermission(): Boolean {
        return AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
    }
}