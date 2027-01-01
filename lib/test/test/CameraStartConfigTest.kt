import types.CameraStartConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Validation rules of [CameraStartConfig] — the input contract every platform camera
 * controller relies on before touching hardware.
 */
class CameraStartConfigTest {

    @Test
    fun singleValueFpsRangeIsValid() {
        assertEquals(30..30, CameraStartConfig(previewFps = IntRange(30, 30)).previewFps)
    }

    @Test
    fun emptyFpsRangeIsRejected() {
        val failure = assertFailsWith<IllegalArgumentException> {
            CameraStartConfig(previewFps = IntRange.EMPTY)
        }
        assertTrue("empty" in failure.message.orEmpty())
    }

    @Test
    fun zeroFpsMinimumIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            CameraStartConfig(previewFps = IntRange(0, 24))
        }
    }

    @Test
    fun negativeFpsIsRejected() {
        assertFailsWith<IllegalArgumentException> {
            CameraStartConfig(previewFps = IntRange(-1, 24))
        }
    }

    @Test
    fun fpsMaximumAbove240IsRejected() {
        assertFailsWith<IllegalArgumentException> {
            CameraStartConfig(previewFps = IntRange(15, 241))
        }
    }

    @Test
    fun fpsMaximumOf240IsAccepted() {
        assertEquals(15..240, CameraStartConfig(previewFps = IntRange(15, 240)).previewFps)
    }

    @Test
    fun cameraIdIsAccepted() {
        assertEquals("cam-1", CameraStartConfig(cameraId = "cam-1").cameraId)
    }

    @Test
    fun blankCameraIdIsRejected() {
        val failure = assertFailsWith<IllegalArgumentException> {
            CameraStartConfig(cameraId = "  ")
        }
        assertTrue("blank" in failure.message.orEmpty())
    }
}
