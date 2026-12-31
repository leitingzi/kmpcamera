@file:OptIn(ExperimentalWasmJsInterop::class)

import org.w3c.dom.mediacapture.MediaStreamTrack
import org.w3c.dom.mediacapture.MediaTrackConstraintSet
import org.w3c.dom.mediacapture.MediaTrackConstraints

internal external interface ExtendedTrackConstraintSet : JsAny {
    var width: JsAny?
    var height: JsAny?
    var aspectRatio: JsAny?
    var frameRate: JsAny?
    var facingMode: JsAny?
    var resizeMode: JsAny?
    var volume: JsAny?
    var sampleRate: JsAny?
    var sampleSize: JsAny?
    var echoCancellation: JsAny?
    var autoGainControl: JsAny?
    var noiseSuppression: JsAny?
    var latency: JsAny?
    var channelCount: JsAny?
    var deviceId: JsAny?
    var groupId: JsAny?
    var torch: Boolean?
    var zoom: Double?
}

private external interface ExtendedMediaTrackConstraints : ExtendedTrackConstraintSet, JsAny {
    var advanced: JsArray<MediaTrackConstraintSet>?
}

private enum class ConstraintKind {
    TORCH,
    ZOOM,
}

internal fun MediaStreamTrack.constraintsWithTorch(enabled: Boolean): MediaTrackConstraints {
    return updatedConstraints(ConstraintKind.TORCH) { it.torch = enabled }
}

internal fun MediaStreamTrack.constraintsWithZoom(ratio: Double): MediaTrackConstraints {
    return updatedConstraints(ConstraintKind.ZOOM) { it.zoom = ratio }
}

private fun MediaStreamTrack.updatedConstraints(
    kind: ConstraintKind,
    append: (ExtendedTrackConstraintSet) -> Unit,
): MediaTrackConstraints {
    val current = getConstraints().unsafeCast<ExtendedMediaTrackConstraints>()
    val next = newJsObject().unsafeCast<ExtendedMediaTrackConstraints>()
    copyStandardConstraints(current, next)
    copyUnchangedExtension(current, next, kind)

    val advanced = ArrayList<MediaTrackConstraintSet>()
    val currentAdvanced = current.advanced
    if (currentAdvanced != null) {
        for (index in 0 until currentAdvanced.length) {
            val entry = currentAdvanced[index] ?: continue
            val source = entry.unsafeCast<ExtendedTrackConstraintSet>()
            val copy = newConstraintSet()
            copyStandardConstraints(source, copy)
            copyUnchangedExtension(source, copy, kind)
            advanced.add(copy.unsafeCast<MediaTrackConstraintSet>())
        }
    }

    val added = newConstraintSet()
    append(added)
    advanced.add(added.unsafeCast())
    next.advanced = advanced.toJsArray()

    return next.unsafeCast()
}

private fun copyStandardConstraints(
    source: ExtendedTrackConstraintSet,
    target: ExtendedTrackConstraintSet,
) {
    source.width?.let { target.width = it }
    source.height?.let { target.height = it }
    source.aspectRatio?.let { target.aspectRatio = it }
    source.frameRate?.let { target.frameRate = it }
    source.facingMode?.let { target.facingMode = it }
    source.resizeMode?.let { target.resizeMode = it }
    source.volume?.let { target.volume = it }
    source.sampleRate?.let { target.sampleRate = it }
    source.sampleSize?.let { target.sampleSize = it }
    source.echoCancellation?.let { target.echoCancellation = it }
    source.autoGainControl?.let { target.autoGainControl = it }
    source.noiseSuppression?.let { target.noiseSuppression = it }
    source.latency?.let { target.latency = it }
    source.channelCount?.let { target.channelCount = it }
    source.deviceId?.let { target.deviceId = it }
    source.groupId?.let { target.groupId = it }
}

private fun copyUnchangedExtension(
    source: ExtendedTrackConstraintSet,
    target: ExtendedTrackConstraintSet,
    kind: ConstraintKind,
) {
    when (kind) {
        ConstraintKind.TORCH -> source.zoom?.let { target.zoom = it }
        ConstraintKind.ZOOM -> source.torch?.let { target.torch = it }
    }
}

private fun newConstraintSet(): ExtendedTrackConstraintSet {
    return newJsObject().unsafeCast()
}

@JsName("Object")
private external fun newJsObject(): JsAny