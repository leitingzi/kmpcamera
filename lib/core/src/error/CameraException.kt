package error

class CameraException(val reason: CameraErrorReason, message: String): Exception(message)