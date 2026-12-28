package com.wingman.app.assist

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async

/**
 * Reply sets the keyboard can be shown again. The server counts every set nobody picks from, and stops a person after too
 * many in a day, so the same ask (same chat, tone and words) must not be written twice: a set still being written is waited
 * for, and a finished one is handed back until it is [ttlMs] old or one of its replies is used. Main thread only.
 */
class ReplyCache<T>(
    private val scope: CoroutineScope,
    private val ttlMs: Long = 30 * 60_000L,
    private val size: Int = 20,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Entry<T>(val at: Long, val value: Deferred<T>)
    private val entries = LinkedHashMap<String, Entry<T>>()

    /** [fresh]: they asked for new ones. [keep]: false for an answer not worth showing again (an error). */
    suspend fun get(key: String, fresh: Boolean, keep: (T) -> Boolean, make: suspend () -> T): T {
        val held = entries[key]?.takeIf { !fresh && now() - it.at < ttlMs }
        val entry = held ?: Entry(now(), scope.async { make() }).also {
            entries.remove(key)
            entries[key] = it
            while (entries.size > size) entries.remove(entries.keys.first())
        }
        val value = try {
            entry.value.await()
        } catch (e: Throwable) {
            if (entries[key] === entry && entry.value.isCompleted) entries.remove(key)     // never hand a failure back again
            throw e
        }
        if (!keep(value) && entries[key] === entry) entries.remove(key)
        return value
    }

    /** Forgets the finished sets [used] says were used: each is charged once, so it isn't offered again. */
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    fun drop(used: (T) -> Boolean) {
        entries.values.removeAll { it.value.isCompleted && !it.value.isCancelled && used(it.value.getCompleted()) }
    }
}
