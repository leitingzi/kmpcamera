import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.test.runTest
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceDiscoverySession
import platform.AVFoundation.AVCaptureDevicePositionUnspecified
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVMediaTypeVideo
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import types.CameraStartConfig
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Camera capability tests for the iOS backend.
 *
 * - Device enumeration and format capabilities are asserted whenever the environment exposes
 *   cameras (hardware device). The iOS Simulator exposes none, so those assertions are skipped
 *   there.
 * - The graceful-degradation path (start() failing with "No camera device available") is
 *   asserted only on camera-less environments (the simulator), where it is deterministic.
 *   Real-device runs that exercise start()/stop() need camera permission and are done through
 *   the app module instead.
 */
class IosCameraCapabilityTest {

    private fun availableVideoDevices(): List<AVCaptureDevice> {
        val discovery = AVCaptureDeviceDiscoverySession.discoverySessionWithDeviceTypes(
            deviceTypes = listOf(AVCaptureDeviceTypeBuiltInWideAngleCamera),
            mediaType = AVMediaTypeVideo,
            position = AVCaptureDevicePositionUnspecified,
        )
        return discovery.devices.filterIsInstance<AVCaptureDevice>()
    }

    @Test
    fun `cameraless environments fail start gracefully`() = runTest {
        if (availableVideoDevices().isNotEmpty()) {
            // Camera hardware present: the graceful no-camera path is not reachable here.
            // Real-device start()/stop() flows are covered by the app module on hardware.
            return@runTest
        }

        val controller = CameraPreviewController()

        val error = assertFailsWith<IllegalStateException> {
            controller.start(CameraStartConfig())
        }
        assertEquals("No camera device available", error.message)
        assertNull(controller.devices.value)
        assertNull(controller.photoOutput.value)
    }

    @Test
    fun `enumerator lists available video devices with stable IDs`() = runTest {
        val cameras = CameraEnumerator().enumerate()
        val devices = AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo)
            .filterIsInstance<AVCaptureDevice>()

        assertEquals(devices.size, cameras.size)
        assertEquals(devices.map { it.uniqueID }, cameras.map { it.id })
        assertEquals(devices.map { it.localizedName }, cameras.map { it.displayName })
    }

    @Test
    fun `unknown cameraId fails gracefully`() = runTest {
        val controller = CameraPreviewController()

        val error = assertFailsWith<IllegalStateException> {
            controller.start(CameraStartConfig(cameraId = "missing-camera-id"))
        }
        assertEquals("Camera not found: missing-camera-id", error.message)
    }

    @OptIn(ExperimentalForeignApi::class)
    @Test
    fun `exposed cameras report non-empty capture formats`() {
        val devices = availableVideoDevices()
        if (devices.isEmpty()) {
            // iOS Simulator: no cameras exposed, nothing to assert here.
            return
        }

        for (device in devices) {
            val format = device.activeFormat()
            val dimensions = CMVideoFormatDescriptionGetDimensions(format.formatDescription)
            assertTrue(
                dimensions.width > 0 && dimensions.height > 0,
                "device ${device.uniqueID} must report a non-empty active format",
            )
        }
    }
}
