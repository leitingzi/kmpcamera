import org.bytedeco.javacv.FFmpegFrameRecorder
import org.bytedeco.javacv.Java2DFrameConverter
import org.bytedeco.javacv.OpenCVFrameGrabber
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.fail

/**
 * Fake-camera tests for the JVM (desktop) backend.
 *
 * There is no injectable camera seam in the library, so the fake camera is a synthetic video
 * file (moving pattern, MJPEG/AVI) recorded with FFmpegFrameRecorder and replayed through
 * [OpenCVFrameGrabber] — the exact grabber class the JVM controller uses. This exercises the
 * frame pipeline deterministically without any physical device.
 */
class JvmFakeCameraSourceTest {

    private val converter = Java2DFrameConverter()

    @Test
    fun `synthetic camera source plays through the library grabber`() {
        val dir = File(Files.createTempDirectory("fake-camera").toUri())
        val file = File(dir, "fake-camera.avi")
        try {
            recordMovingPattern(file, frames = 30, fps = 5.0)

            OpenCVFrameGrabber(file).use { grabber ->
                grabber.start()
                try {
                    assertEquals(FRAME_WIDTH, grabber.imageWidth)
                    assertEquals(FRAME_HEIGHT, grabber.imageHeight)

                    val first = nextFrame(grabber)
                    assertEquals(FRAME_WIDTH, first.width)
                    assertEquals(FRAME_HEIGHT, first.height)

                    // The pattern toggles per frame, so consecutive frames must differ like a
                    // live camera feed — a static image would fail this.
                    val lumaA = centerLuma(nextFrame(grabber))
                    val lumaB = centerLuma(nextFrame(grabber))
                    assertNotEquals(lumaA, lumaB)
                } finally {
                    grabber.stop()
                }
            }
        } finally {
            file.delete()
            dir.delete()
        }
    }

    private fun nextFrame(grabber: OpenCVFrameGrabber): BufferedImage {
        val frame = grabber.grab() ?: fail("fake camera must deliver decoded frames")
        return converter.getBufferedImage(frame)
    }

    /** Records [frames] frames of a center-square white/black toggling pattern as MJPEG AVI. */
    private fun recordMovingPattern(file: File, frames: Int, fps: Double) {
        val recorder = FFmpegFrameRecorder(file, FRAME_WIDTH, FRAME_HEIGHT)
        recorder.videoCodecName = "mjpeg"
        recorder.format = "avi"
        recorder.frameRate = fps
        recorder.start()
        try {
            repeat(frames) { index ->
                recorder.record(converter.convert(drawFrame(index % 2 == 0)))
            }
        } finally {
            recorder.stop()
            recorder.release()
        }
    }

    private fun drawFrame(brightCenter: Boolean): BufferedImage {
        val image = BufferedImage(FRAME_WIDTH, FRAME_HEIGHT, BufferedImage.TYPE_3BYTE_BGR)
        val graphics = image.createGraphics()
        graphics.paint = if (brightCenter) Color.WHITE else Color.BLACK
        graphics.fillRect(0, 0, FRAME_WIDTH, FRAME_HEIGHT)
        graphics.paint = if (brightCenter) Color.BLACK else Color.WHITE
        graphics.fillRect(FRAME_WIDTH / 2 - 40, FRAME_HEIGHT / 2 - 40, 80, 80)
        graphics.dispose()
        return image
    }

    /** Samples the center pixel, which is always well inside the toggling square. */
    private fun centerLuma(image: BufferedImage): Int {
        val pixel = image.getRGB(FRAME_WIDTH / 2, FRAME_HEIGHT / 2)
        val red = (pixel shr 16) and 0xFF
        val green = (pixel shr 8) and 0xFF
        val blue = pixel and 0xFF
        return (red + green + blue) / 3
    }

    private companion object {
        const val FRAME_WIDTH = 320
        const val FRAME_HEIGHT = 240
    }
}
