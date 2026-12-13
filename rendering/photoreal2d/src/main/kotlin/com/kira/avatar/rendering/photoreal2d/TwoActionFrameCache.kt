package com.kira.avatar.rendering.photoreal2d

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Bounded two-action frame cache enforcing the spec §3.5 memory budget:
 * at most two decoded actions (current + predicted next) are kept in memory at any time,
 * and all entries are evicted when the avatar is hidden off-edge.
 */
class TwoActionFrameCache<T>(
    private val maxActions: Int = DEFAULT_MAX_ACTIONS,
) {
    init {
        require(maxActions >= 1) { "maxActions must be at least 1." }
    }

    private data class CacheEntry<T>(
        val targetWidthPx: Int,
        val targetHeightPx: Int,
        val frames: List<T>,
    )

    private data class LoadKey(
        val actionKey: String,
        val targetWidthPx: Int,
        val targetHeightPx: Int,
    )

    private val mutex = Mutex()
    private val entries = LinkedHashMap<String, CacheEntry<T>>(maxActions, 0.75f, true)
    private val inFlight = mutableMapOf<LoadKey, CompletableDeferred<List<T>>>()

    suspend fun getOrLoad(
        actionKey: String,
        targetWidthPx: Int,
        targetHeightPx: Int,
        loader: suspend () -> List<T>,
    ): List<T> {
        val key = LoadKey(actionKey, targetWidthPx, targetHeightPx)
        while (true) {
            currentCoroutineContext().ensureActive()
            val existingDeferred: CompletableDeferred<List<T>>?
            val createdDeferred: CompletableDeferred<List<T>>?

            mutex.withLock {
                val cached = entries[actionKey]
                if (cached != null &&
                    cached.targetWidthPx == targetWidthPx &&
                    cached.targetHeightPx == targetHeightPx
                ) {
                    return cached.frames
                }

                val ongoing = inFlight[key]
                if (ongoing != null) {
                    existingDeferred = ongoing
                    createdDeferred = null
                } else {
                    val deferred = CompletableDeferred<List<T>>()
                    inFlight[key] = deferred
                    existingDeferred = null
                    createdDeferred = deferred
                }
            }

            if (existingDeferred != null) {
                try {
                    return existingDeferred.await()
                } catch (e: CancellationException) {
                    // If only the leader coroutine was cancelled, retry instead of failing active waiters.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }

            val deferred = checkNotNull(createdDeferred)
            return try {
                val decoded = loader()
                mutex.withLock {
                    entries[actionKey] = CacheEntry(
                        targetWidthPx = targetWidthPx,
                        targetHeightPx = targetHeightPx,
                        frames = decoded,
                    )
                    trimToMaxLocked()
                    if (inFlight[key] === deferred) {
                        inFlight.remove(key)
                    }
                }
                deferred.complete(decoded)
                decoded
            } catch (t: Throwable) {
                mutex.withLock {
                    if (inFlight[key] === deferred) {
                        inFlight.remove(key)
                    }
                }
                deferred.completeExceptionally(t)
                throw t
            }
        }
    }

    /**
     * Retains only actions in [keysToKeep] (up to [maxActions]), evicting all others.
     */
    suspend fun retainOnly(keysToKeep: Set<String>) {
        mutex.withLock {
            val iterator = entries.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.key !in keysToKeep) {
                    iterator.remove()
                }
            }
            trimToMaxLocked()
        }
    }

    /**
     * Releases all cached frames (e.g., when Kira enters `HIDDEN_EDGE`).
     */
    suspend fun clear() {
        mutex.withLock {
            entries.clear()
        }
    }

    internal suspend fun cachedActionKeys(): Set<String> = mutex.withLock {
        entries.keys.toSet()
    }

    private fun trimToMaxLocked() {
        val iterator = entries.entries.iterator()
        while (entries.size > maxActions && iterator.hasNext()) {
            iterator.next()
            iterator.remove()
        }
    }

    companion object {
        const val DEFAULT_MAX_ACTIONS = 2
    }
}
