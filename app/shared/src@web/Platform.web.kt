package org.example.kmpcamera

class WebPlatform : Platform {
    override val name: String = "Web"
    override val supportsPreviewOverlay: Boolean = false
}

actual fun getPlatform(): Platform = WebPlatform()
