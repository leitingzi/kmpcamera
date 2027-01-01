@file:OptIn(ExperimentalWasmJsInterop::class)

import kotlinx.coroutines.test.runTest
import types.CameraLens
import types.CameraStartConfig
import org.w3c.dom.HTMLVideoElement
import org.w3c.dom.mediacapture.MediaStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/**
 * Fake-camera tests for the web (js/wasmJs) backend.
 *
 * Amper runs these tests in headless Chromium, so the fake camera source is a live
 * `canvas.captureStream()` — a real `MediaStream` with a real `MediaStreamTrack` whose
 * `stop`/`getSettings` are patched for observation. That keeps Kotlin/Wasm's checked
 * external-interface casts happy while giving deterministic, camera-free behaviour. A plain
 * JS-object fallback is used on environments without canvas capture (Node).
 *
 * `navigator.mediaDevices.getUserMedia` is replaced per-test, so no permission dialog is
 * involved and no physical camera is required.
 */
class FakeMediaStreamTest {

    private fun startConfig(lens: CameraLens) = CameraStartConfig(lens = lens)

    @Test
    fun `start binds fake stream, reports facing mode and stop releases tracks`() = runTest {
        val fake = createFakeCamera(true)
        installFulfilledGetUserMedia(fake.stream)

        val controller = CameraPreviewController()
        try {
            controller.start(startConfig(CameraLens.BACK))

            assertNotNull(controller.mediaStream.value, "start() must publish the active stream")
            assertNotNull(controller.videoTrack.value, "start() must publish the video track")
            assertEquals("environment", controller.facingMode.value, "facing mode must come from the track settings")
            assertFalse(fake.isStopped(), "tracks must stay alive while the camera is active")

            controller.stop()

            assertTrue(fake.isStopped(), "stop() must stop the underlying tracks")
            assertNull(controller.mediaStream.value)
            assertNull(controller.videoTrack.value)
            assertNull(controller.facingMode.value)
        } finally {
            fake.dispose()
        }
    }

    @Test
    fun `attach binds stream to video element and stop clears it`() = runTest {
        val fake = createFakeCamera(false)
        installFulfilledGetUserMedia(fake.stream)

        val controller = CameraPreviewController()
        val video = createVideoElement()
        controller.attach(video)

        try {
            controller.start(startConfig(CameraLens.FRONT))

            assertSame(controller.mediaStream.value, video.srcObject)
            assertEquals("user", controller.facingMode.value, "front lens maps to the user-facing mode")

            controller.stop()

            assertNull(video.srcObject, "stop() must detach the stream from the video element")
        } finally {
            fake.dispose()
        }
    }

    @Test
    fun `start throws when getUserMedia is denied`() = runTest {
        installRejectedGetUserMedia()

        val controller = CameraPreviewController()

        val error = assertFailsWith<IllegalStateException> {
            controller.start(startConfig(CameraLens.BACK))
        }
        assertEquals("Camera permission denied or unavailable", error.message)
        assertNull(controller.mediaStream.value)
    }

    @Test
    fun `facing mode falls back to lens mapping when track reports none`() = runTest {
        val fake = createFakeCamera(reportFacingMode = false)
        installFulfilledGetUserMedia(fake.stream)

        val controller = CameraPreviewController()
        try {
            controller.start(startConfig(CameraLens.FRONT))

            assertEquals("user", controller.facingMode.value)
        } finally {
            controller.stop()
            fake.dispose()
        }
    }

    @Test
    fun `enumerate returns video input devices and ignores blank device IDs`() = runTest {
        installFakeEnumerateDevices()

        val cameras = CameraEnumerator().enumerate()

        assertEquals(2, cameras.size)
        assertEquals("cam-back", cameras[0].id)
        assertEquals("Back Camera", cameras[0].displayName)
        assertNull(cameras[0].lens)
        assertEquals("cam-front", cameras[1].id)
        assertEquals("Camera 2", cameras[1].displayName)
    }

    @Test
    fun `start with cameraId requests exact deviceId`() = runTest {
        val fake = createFakeCamera(reportFacingMode = false)
        installGetUserMediaCapturingConstraints(fake.stream)

        val controller = CameraPreviewController()
        try {
            controller.start(startConfig(CameraLens.BACK).copy(cameraId = "cam-2"))

            assertEquals("cam-2", lastExactDeviceId())
        } finally {
            controller.stop()
            fake.dispose()
        }
    }
}

private external interface FakeCamera {
    val stream: MediaStream

    fun isStopped(): Boolean

    fun dispose()
}

/**
 * Builds a live fake camera: a canvas-driven `captureStream()` in browsers (real MediaStream,
 * real track — patched for observability), or a plain JS object where those APIs are absent.
 */
@JsFun(
    """(reportFacingMode) => {
    const state = { stopped: false, disposed: false };
    const makePlain = () => {
        const track = {
            kind: 'video',
            label: 'kmpcamera-fake',
            stop: () => { state.stopped = true; },
            getSettings: () => (reportFacingMode ? { facingMode: 'environment', frameRate: 10 } : {}),
        };
        const stream = { active: true, getVideoTracks: () => [track], getTracks: () => [track] };
        return stream;
    };
    let stream = null;
    if (typeof document !== 'undefined' && typeof MediaStream === 'function') {
        const canvas = document.createElement('canvas');
        canvas.width = 320;
        canvas.height = 240;
        const ctx = canvas.getContext('2d');
        if (ctx && typeof canvas.captureStream === 'function') {
            let tick = 0;
            const paint = () => {
                ctx.fillStyle = (tick++ % 2 === 0) ? '#ffffff' : '#000000';
                ctx.fillRect(0, 0, 320, 240);
            };
            paint();
            const timer = setInterval(paint, 100);
            stream = canvas.captureStream(10);
            const track = stream.getVideoTracks()[0];
            const originalStop = track.stop.bind(track);
            Object.defineProperty(track, 'stop', { configurable: true, value: () => { state.stopped = true; originalStop(); } });
            if (reportFacingMode) {
                Object.defineProperty(track, 'getSettings', { configurable: true, value: () => ({ facingMode: 'environment', frameRate: 10 }) });
            }
            state.dispose = () => { state.disposed = true; clearInterval(timer); };
        }
    }
    if (stream === null) {
        stream = makePlain();
        state.dispose = () => { state.disposed = true; };
    }
    return { stream: stream, isStopped: () => state.stopped, dispose: () => state.dispose() };
}""",
)
private external fun createFakeCamera(reportFacingMode: Boolean): FakeCamera

@JsFun(
    """() => document.createElement('video')""",
)
private external fun createVideoElement(): HTMLVideoElement

@JsFun(
    """(stream) => {
    navigator.mediaDevices.getUserMedia = () => Promise.resolve(stream);
}""",
)
private external fun installFulfilledGetUserMedia(stream: MediaStream)

@JsFun(
    """() => {
    navigator.mediaDevices.getUserMedia = () => Promise.reject(new Error('NotAllowedError: permission denied'));
}""",
)
private external fun installRejectedGetUserMedia()

@JsFun(
    """() => {
    navigator.mediaDevices.enumerateDevices = () => Promise.resolve([
        { deviceId: '', kind: 'videoinput', label: '', groupId: '' },
        { deviceId: 'cam-back', kind: 'videoinput', label: 'Back Camera', groupId: 'g1' },
        { deviceId: 'mic-1', kind: 'audioinput', label: 'Microphone', groupId: 'g1' },
        { deviceId: 'cam-front', kind: 'videoinput', label: '', groupId: 'g2' },
    ]);
}""",
)
private external fun installFakeEnumerateDevices()

@JsFun(
    """(stream) => {
    navigator.mediaDevices.getUserMedia = (constraints) => {
        globalThis.__kmpcameraLastConstraints = constraints;
        return Promise.resolve(stream);
    };
}""",
)
private external fun installGetUserMediaCapturingConstraints(stream: MediaStream)

@JsFun(
    """() => {
    const c = globalThis.__kmpcameraLastConstraints;
    return (c && c.video && c.video.deviceId && c.video.deviceId.exact) || '';
}""",
)
private external fun lastExactDeviceId(): String
