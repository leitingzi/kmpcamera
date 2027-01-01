package type

/**
 * State of the camera flash unit used as a torch (continuous light).
 *
 * [Unavailable] means the current platform, device or bound camera has no controllable
 * flash unit. Callers should disable their torch UI in that case.
 */
enum class TorchState {
    Off,
    On,
    Unavailable,
}

/** Flash mode used by the next still photo capture. */
enum class FlashMode {
    Off,
    On,
    Auto,
}

/**
 * State of the photo flash of the bound camera.
 *
 * [supportedModes] lists the modes the capture backend accepts; when it contains a single mode
 * (or is empty) the flash is not controllable and [isAvailable] is false.
 */
data class FlashState(
    val mode: FlashMode = FlashMode.Off,
    val supportedModes: Set<FlashMode> = emptySet(),
) {
    /** Whether the bound camera exposes more than one photo flash mode. */
    val isAvailable: Boolean
        get() = supportedModes.size > 1

    companion object {
        val Unavailable = FlashState()
    }
}
