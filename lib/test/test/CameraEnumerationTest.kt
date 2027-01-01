import LogLevel
import types.CameraDeviceInfo
import types.CameraLens
import types.CameraStartConfig
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Common state transitions for selecting an enumerated camera.
 *
 * Platform-specific enumeration and binding are covered by the android/jvm/web/ios test suites;
 * here we verify that the shared ViewModel keeps [types.CameraState.cameraId] and
 * [types.CameraState.lens] in sync with the start config.
 */
class CameraEnumerationTest {

    private var previousLogLevel = LogLevel.DEBUG

    // Common tests run against the android source set's platformLog on the JVM test runtime,
    // where android.util.Log is not mocked.
    @BeforeTest
    fun silenceLogger() {
        previousLogLevel = CameraLogger.level
        CameraLogger.level = LogLevel.ERROR
    }

    @AfterTest
    fun restoreLogger() {
        CameraLogger.level = previousLogLevel
    }

    @Test
    fun `initial state reflects cameraId from start config`() {
        val config = CameraStartConfig(cameraId = "usb-1", lens = CameraLens.FRONT)
        val viewModel = CameraPreviewViewModel(initialConfig = config)

        assertEquals("usb-1", viewModel.state.value.cameraId)
        assertEquals(CameraLens.FRONT, viewModel.state.value.lens)
    }

    @Test
    fun `setCamera updates cameraId and lens hint`() {
        val viewModel = CameraPreviewViewModel()
        viewModel.setCamera(CameraDeviceInfo("0", "Back camera", CameraLens.BACK))

        assertEquals("0", viewModel.state.value.cameraId)
        assertEquals(CameraLens.BACK, viewModel.state.value.lens)

        viewModel.setCamera(CameraDeviceInfo("1", "Front camera", CameraLens.FRONT))

        assertEquals("1", viewModel.state.value.cameraId)
        assertEquals(CameraLens.FRONT, viewModel.state.value.lens)
    }

    @Test
    fun `setCamera keeps previous lens when device lens is unknown`() {
        val viewModel = CameraPreviewViewModel(initialConfig = CameraStartConfig(lens = CameraLens.BACK))
        viewModel.setCamera(CameraDeviceInfo("usb-2", "USB camera", lens = null))

        assertEquals("usb-2", viewModel.state.value.cameraId)
        assertEquals(CameraLens.BACK, viewModel.state.value.lens)
    }

    @Test
    fun `setLens clears specific camera selection`() {
        val viewModel = CameraPreviewViewModel(initialConfig = CameraStartConfig(cameraId = "0"))
        viewModel.setLens(CameraLens.FRONT)

        assertNull(viewModel.state.value.cameraId)
        assertEquals(CameraLens.FRONT, viewModel.state.value.lens)
    }

    @Test
    fun `setCameraId clears selection with null`() {
        val viewModel = CameraPreviewViewModel(initialConfig = CameraStartConfig(cameraId = "0"))
        viewModel.setCameraId(null)

        assertNull(viewModel.state.value.cameraId)
        assertEquals(CameraLens.BACK, viewModel.state.value.lens)
    }
}
