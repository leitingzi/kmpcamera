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
