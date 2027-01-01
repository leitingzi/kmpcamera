enum class PreviewMode {
    /** Native browser rendering: MediaStream -> visible HTMLVideoElement. */
    VIDEO,

    /** Compose rendering: HTMLVideoElement -> Canvas -> ImageBitmap -> Compose Canvas. */
    CANVAS;

    companion object {
        val DEFAULT = VIDEO
    }
}
