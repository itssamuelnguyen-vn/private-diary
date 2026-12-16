package app.privatediary.data.photo

import app.privatediary.security.SessionManager
import app.privatediary.security.SessionState
import java.lang.ref.WeakReference

/**
 * The decoded photos in RAM (SPEC 6.6, 9.1; phase 3a, instead of Coil): a least-recently-used cache of at most
 * [maxBytes], never on disk. Every entry is keyed by the session's lock generation: [put] refuses (and releases) an
 * image decoded under a generation that is no longer current, so a decode that finishes after a lock is never shown
 * nor kept; [get] never returns one of an earlier session. [clear] runs from the lock listener and again as a close
 * step of the lock: everything goes and is [release]d (Android: erased, then recycled, on the main thread).
 *
 * Images pushed out by the size limit, replaced or [forget]ten are not released at once: a screen may still be drawing
 * them. They are remembered (weakly, so they can be garbage collected) and released by [clear] too.
 * Thread-safe.
 */
class PhotoCache<V : Any>(
    private val session: SessionManager,
    private val maxBytes: Long,
    private val sizeOf: (V) -> Long,
    private val release: (List<V>) -> Unit,
) {
    private data class Key(val generation: Long, val photoId: String, val maxEdge: Int)

    private val guard = Any()
    private val entries = LinkedHashMap<Key, V>(INITIAL_CAPACITY, LOAD_FACTOR, true)
    private val dropped = mutableListOf<WeakReference<V>>()
    private var bytes = 0L

    /** The generation to pass to [get] and [put]; read it before the decode starts. */
    fun generation(): Long = session.lockGeneration()

    /** The image of [photoId] decoded for [maxEdge], if it is cached for the current session. */
    fun get(generation: Long, photoId: String, maxEdge: Int): V? = synchronized(guard) {
        if (current(generation)) entries[Key(generation, photoId, maxEdge)] else null
    }

    /**
     * Keeps [value], decoded under [generation]. False when the app locked since (or is locked): [value] is released
     * at once and must not be shown.
     */
    fun put(generation: Long, photoId: String, maxEdge: Int, value: V): Boolean {
        val kept = synchronized(guard) {
            if (current(generation)) {
                entries.put(Key(generation, photoId, maxEdge), value)?.let(::drop)
                bytes += sizeOf(value)
                trim()
                true
            } else {
                false
            }
        }
        if (!kept) release(listOf(value))
        return kept
    }

    /** Drops every size of [photoId] (a removed photo); not released, a screen may still show it this frame. */
    fun forget(photoId: String) = synchronized(guard) {
        val it = entries.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            if (e.key.photoId == photoId) {
                it.remove()
                drop(e.value)
            }
        }
    }

    /** Lock listener and close step of the lock (SPEC 6.6): drops and releases everything. */
    fun clear() {
        val all = synchronized(guard) {
            (entries.values + dropped.mapNotNull { it.get() }).also {
                entries.clear()
                dropped.clear()
                bytes = 0
            }
        }
        if (all.isNotEmpty()) release(all)
    }

    /** Images cached now (tests). */
    internal fun size(): Int = synchronized(guard) { entries.size }

    /** Called under [guard]: drops the least recently used images past [maxBytes]; always keeps the newest one. */
    private fun trim() {
        val it = entries.entries.iterator()
        while (bytes > maxBytes && entries.size > 1 && it.hasNext()) {
            val e = it.next()
            it.remove()
            drop(e.value)
        }
    }

    /** Called under [guard]: [value] has left [entries]. */
    private fun drop(value: V) {
        bytes -= sizeOf(value)
        dropped.removeAll { it.get() == null }
        dropped += WeakReference(value)
    }

    private fun current(generation: Long) =
        session.lockGeneration() == generation && session.state.value == SessionState.Unlocked

    override fun toString() = "PhotoCache(***)"

    private companion object {
        const val INITIAL_CAPACITY = 16
        const val LOAD_FACTOR = 0.75f
    }
}
