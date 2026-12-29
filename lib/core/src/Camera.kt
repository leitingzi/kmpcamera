interface Camera: AutoCloseable {
    suspend fun requestPermission(): Boolean
    suspend fun startPreview()
    suspend fun takePhoto(): ByteArray
    override fun close()
}