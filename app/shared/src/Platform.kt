package org.example.kmpcamera

interface Platform {
    val name: String
}

expect fun getPlatform(): Platform
