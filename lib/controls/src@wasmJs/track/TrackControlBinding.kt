package track

/** Binding returned by [TrackControl.acquire] for one controller using a track. */
internal class TrackControlBinding internal constructor(
    private val session: TrackControl.Session,
    private val onEnded: () -> Unit,
) {
    private var released = false

    /** Runs [block] while holding the track's constraint lock. */
    suspend fun <T> withConstraintLock(block: suspend () -> T): T =
        TrackControl.withConstraintLock(session, block)

    fun release() {
        if (released) return
        released = true
        TrackControl.release(session, onEnded)
    }
}