package org.example.kmpcamera

interface Platform {
    val name: String

    /**
     * Whether Compose controls can be drawn above the native preview content.
     * On Web the video element lives in a DOM layer above the Compose canvas.
     */
    val supportsPreviewOverlay: Boolean get() = true
}

expect fun getPlatform(): Platform
