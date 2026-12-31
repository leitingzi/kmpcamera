package org.example.kmpcamera

class WasmPlatform : Platform {
    override val name: String = "Web with Kotlin/Wasm"
    override val supportsPreviewOverlay: Boolean = false
}

actual fun getPlatform(): Platform = WasmPlatform()
