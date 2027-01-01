import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.bytedeco.opencv.opencv_videoio.VideoCapture
import org.junit.jupiter.api.Assumptions.assumeFalse
import org.junit.jupiter.api.Assumptions.assumeTrue
import types.CameraLens
import types.CameraStartConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Real-camera tests for the JVM (desktop) backend.
 *
 * These tests drive the public [CameraPreviewController] through real webcam hardware when one
 * is attached to the machine. When no camera exists (e.g. CI), the hardware tests are skipped
 * via assumptions, and the no-camera behaviour (graceful failure) is asserted instead.
 */
class JvmRealCameraTest {

    /** Probes OpenCV camera indices 0..4 the same way the JVM controller does. */
    private fun probeCameraIndex(): Int? {
        for (index in 0..4) {
            val capture = VideoCapture(index)
            try {
                if (capture.isOpened()) return index
            } finally {
                runCatching { capture.release() }
            }
        }
        return null
    }

    @Test
    fun `start fails gracefully when no camera device exists`() {
        assumeFalse(probeCameraIndex() != null) { "A webcam is attached; graceful no-camera path only applies to camera-less machines" }

        val controller = CameraPreviewController()

        val error = assertFailsWith<IllegalStateException> {
            runBlocking { controller.start(CameraStartConfig()) }
        }
        assertEquals("No camera device available", error.message)
        assertNull(controller.camera.value)
        assertNull(controller.frames.value)
    }

    @Test
    fun `real webcam produces preview frames and is released on stop`() = runBlocking {
        val probedIndex = probeCameraIndex()
        assumeTrue(probedIndex != null) { "No webcam attached to this machine; run on a desktop with a camera" }

        val controller = CameraPreviewController()
        try {
            controller.start(CameraStartConfig(lens = CameraLens.BACK))

            val device = assertNotNull(controller.camera.value, "start() must bind a camera device")
            assertEquals(probedIndex, device.index)

            withTimeout(10_000) {
                while (controller.frames.value == null) delay(50)
            }
            val frame = assertNotNull(controller.frames.value, "preview frames must flow after start()")
            assertTrue(frame.width > 0 && frame.height > 0, "frames must have a non-empty resolution")

            controller.stop()
            assertNull(controller.camera.value, "stop() must release the bound camera device")
            assertNull(controller.frames.value, "stop() must clear the frame stream")
        } finally {
            controller.stop()
        }
    }

    @Test
    fun `restart rebinds the camera after stop`() = runBlocking {
        assumeTrue(probeCameraIndex() != null) { "No webcam attached to this machine; run on a desktop with a camera" }

        val controller = CameraPreviewController()
        try {
            controller.start(CameraStartConfig(lens = CameraLens.BACK))
            controller.stop()

            controller.start(CameraStartConfig(lens = CameraLens.BACK))
            withTimeout(10_000) {
                while (controller.frames.value == null) delay(50)
            }
            assertNotNull(controller.camera.value, "second start() must rebind a camera device")
            controller.stop()
        } finally {
            controller.stop()
        }
    }

    @Test
    fun `enumerate returns every probed camera index`() = runBlocking {
        val expected = (0..4).filter { index ->
            val capture = VideoCapture(index)
            try {
                capture.isOpened()
            } finally {
                try {
                    capture.release()
                } catch (_: Throwable) {
                    // Ignore cleanup errors while probing.
                }
            }
        }

        val cameras = CameraEnumerator().enumerate()

        assertEquals(expected, cameras.map { it.id.toInt() })
        cameras.forEach { assertEquals("Camera ${it.id}", it.displayName) }
        assertEquals(CameraLens.BACK, cameras.firstOrNull()?.lens)
        if (cameras.size > 1) {
            assertEquals(CameraLens.FRONT, cameras[1].lens)
        }
    }

    @Test
    fun `start with enumerated cameraId binds that camera`() = runBlocking {
        val camera = CameraEnumerator().enumerate().firstOrNull()
        assumeTrue(camera != null) { "No webcam attached to this machine; run on a desktop with a camera" }

        val controller = CameraPreviewController()
        try {
            controller.start(CameraStartConfig(cameraId = camera!!.id))
            assertEquals(camera.id.toInt(), controller.camera.value?.index)
        } finally {
            controller.stop()
        }
    }

    @Test
    fun `start with unknown cameraId fails with camera not found`() = runBlocking {
        val controller = CameraPreviewController()

        val error = assertFailsWith<IllegalStateException> {
            controller.start(CameraStartConfig(cameraId = "99"))
        }
        assertEquals("Camera not found: 99", error.message)
    }
}
