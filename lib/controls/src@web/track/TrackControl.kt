@file:OptIn(ExperimentalWasmJsInterop::class)

package track

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.w3c.dom.mediacapture.MediaStreamTrack

@JsFun("""(track, token, onEnded) => {
    const root = globalThis;
    const registry = root.__kmpCameraTrackEndedListeners || (root.__kmpCameraTrackEndedListeners = new WeakMap());
    let listeners = registry.get(track);
    if (!listeners) {
        listeners = new Map();
        registry.set(track, listeners);
    }
    const handler = () => onEnded();
    listeners.set(token, handler);
    track.addEventListener('ended', handler);
}""")
private external fun addTrackEndedListener(track: MediaStreamTrack, token: Int, onEnded: () -> Unit)

@JsFun("""(track, token) => {
    const root = globalThis;
    const registry = root.__kmpCameraTrackEndedListeners;
    if (!registry) return;
    const listeners = registry.get(track);
    if (!listeners) return;
    const handler = listeners.get(token);
    if (!handler) return;
    listeners.delete(token);
    track.removeEventListener('ended', handler);
    if (listeners.size === 0) registry.delete(track);
}""")
private external fun removeTrackEndedListener(track: MediaStreamTrack, token: Int)

/**
 * Coordinates access to a shared [MediaStreamTrack] across platform controllers.
 *
 * `applyConstraints` calls are serialized per track so zoom and torch cannot race each other
 * or overwrite constraints read before the other request completes. Track `ended` listeners
 * are multiplexed through `addEventListener` so controllers do not overwrite `track.onended`.
 */
internal object TrackControl {
    internal class Session(val track: MediaStreamTrack) {
        val constraintLock = Mutex()
        val endedListeners = mutableListOf<() -> Unit>()
        var references = 0
        var activeConstraintCalls = 0
        var endedListenerToken = 0
    }

    private val sessions = mutableListOf<Session>()
    private var nextListenerToken = 1

    fun acquire(track: MediaStreamTrack, onEnded: () -> Unit): TrackControlBinding {
        val session = sessions.firstOrNull { it.track === track }
            ?: Session(track).also { sessions += it }
        session.references++
        session.endedListeners += onEnded
        registerEndedListener(session)
        return TrackControlBinding(session, onEnded)
    }

    suspend fun <T> withConstraintLock(session: Session, block: suspend () -> T): T {
        session.activeConstraintCalls++
        try {
            return session.constraintLock.withLock { block() }
        } finally {
            session.activeConstraintCalls--
            removeSessionIfUnused(session)
        }
    }

    fun release(session: Session, onEnded: () -> Unit) {
        session.endedListeners.remove(onEnded)
        session.references--
        if (session.references <= 0) {
            session.endedListeners.clear()
            unregisterEndedListener(session)
            removeSessionIfUnused(session)
        }
    }

    private fun removeSessionIfUnused(session: Session) {
        if (session.references <= 0 && session.activeConstraintCalls == 0) {
            unregisterEndedListener(session)
            sessions.remove(session)
        }
    }

    private fun registerEndedListener(session: Session) {
        if (session.endedListenerToken != 0) return
        val token = nextListenerToken++
        session.endedListenerToken = token
        addTrackEndedListener(session.track, token) { onTrackEnded(session) }
    }

    private fun unregisterEndedListener(session: Session) {
        val token = session.endedListenerToken
        if (token == 0) return
        session.endedListenerToken = 0
        removeTrackEndedListener(session.track, token)
    }

    private fun onTrackEnded(session: Session) {
        val listeners = session.endedListeners.toList()
        session.endedListeners.clear()
        listeners.forEach { it() }
    }
}