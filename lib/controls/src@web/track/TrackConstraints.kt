@file:OptIn(ExperimentalWasmJsInterop::class)

package track

import kotlinx.coroutines.suspendCancellableCoroutine
import org.w3c.dom.mediacapture.MediaStreamTrack
import kotlin.coroutines.resume

/** Reads `min`/`max`/`step` of a `MediaSettingsRange` capability, or NaN when unsupported. */
@JsFun("""(track, key, bound) => {
    const caps = track && typeof track.getCapabilities === 'function' ? track.getCapabilities() : null;
    const range = caps ? caps[key] : null;
    const value = range ? range[bound] : undefined;
    return typeof value === 'number' ? value : NaN;
}""")
internal external fun capabilityRange(track: MediaStreamTrack, key: String, bound: String): Double

/** Whether a `MeteringMode` capability list contains [mode] (e.g. `manual`, `continuous`). */
@JsFun("""(track, key, mode) => {
    const caps = track && typeof track.getCapabilities === 'function' ? track.getCapabilities() : null;
    const modes = caps ? caps[key] : null;
    if (Array.isArray(modes)) return modes.includes(mode);
    return modes === mode;
}""")
internal external fun capabilityHasMode(track: MediaStreamTrack, key: String, mode: String): Boolean

/** Reads a numeric `MediaTrackSettings` value, or NaN when unsupported. */
@JsFun("""(track, key) => {
    const settings = track && typeof track.getSettings === 'function' ? track.getSettings() : null;
    const value = settings ? settings[key] : undefined;
    return typeof value === 'number' ? value : NaN;
}""")
internal external fun numericSetting(track: MediaStreamTrack, key: String): Double

/** Reads a string `MediaTrackSettings` value, or an empty string when unsupported. */
@JsFun("""(track, key) => {
    const settings = track && typeof track.getSettings === 'function' ? track.getSettings() : null;
    const value = settings ? settings[key] : undefined;
    return typeof value === 'string' ? value : '';
}""")
internal external fun stringSetting(track: MediaStreamTrack, key: String): String

/** Serializes raw JSON constraint values, e.g. `{"exposureMode":"manual","iso":400}`. */
internal fun constraintValues(values: Map<String, String>): String =
    values.entries.joinToString(prefix = "{", postfix = "}") { (key, value) -> "\"$key\":$value" }

/** Serializes the constraint keys to remove from every existing advanced entry. */
internal fun clearKeysJson(keys: List<String>): String =
    keys.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }

/**
 * Applies Image Capture constraints on [track] while preserving the other constraints.
 *
 * `applyConstraints` replaces the whole constraint set, so resolution/frame rate and advanced
 * entries from other controllers are copied. Chromium's Image Capture path only handles the first
 * advanced entry and treats bare values as required, so the managed entry is placed first.
 */
internal suspend fun applyTrackConstraints(
    track: MediaStreamTrack,
    values: String,
    clearKeys: String,
): Boolean = suspendCancellableCoroutine { continuation ->
    applyTrackConstraintsJs(track, values, clearKeys) { applied ->
        continuation.resume(applied)
    }
}

@JsFun("""(track, valuesJson, clearKeysJson, onResult) => {
    try {
        const values = JSON.parse(valuesJson);
        const clearKeys = JSON.parse(clearKeysJson);
        const current = track && typeof track.getConstraints === 'function'
            ? track.getConstraints()
            : null;
        const next = {};
        if (current && typeof current === 'object') {
            for (const key of Object.keys(current)) {
                if (key === 'advanced' || clearKeys.includes(key) || key in values) continue;
                next[key] = current[key];
            }
        }
        const managed = {};
        for (const key of Object.keys(values)) managed[key] = values[key];
        const advanced = [managed];
        if (current && Array.isArray(current.advanced)) {
            for (const entry of current.advanced) {
                if (!entry || typeof entry !== 'object') continue;
                const copy = {};
                for (const key of Object.keys(entry)) {
                    if (!clearKeys.includes(key) && !(key in managed)) copy[key] = entry[key];
                }
                if (Object.keys(copy).length > 0) advanced.push(copy);
            }
        }
        next.advanced = advanced;

        const promise = track.applyConstraints(next);
        if (promise && typeof promise.then === 'function') {
            promise.then(() => onResult(true), () => onResult(false));
        } else {
            onResult(true);
        }
    } catch (error) {
        onResult(false);
    }
}""")
private external fun applyTrackConstraintsJs(
    track: MediaStreamTrack,
    valuesJson: String,
    clearKeysJson: String,
    onResult: (Boolean) -> Unit,
)
