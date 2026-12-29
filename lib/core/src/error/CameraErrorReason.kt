package error

enum class CameraErrorReason {
    PERMISSION_DENIED,
    NO_CAMERA,
    BUSY,
    CAPTURE_FAILED,
    CLOSED,
    UNSUPPORTED
}