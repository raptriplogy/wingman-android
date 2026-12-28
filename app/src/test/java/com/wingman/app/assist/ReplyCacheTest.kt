package com.wingman.app.assist

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class ReplyCacheTest {
    private var clock = 0L
    private var made = 0

    private fun cache() = ReplyCache<String>(CoroutineScope(Dispatchers.Unconfined), ttlMs = 100, size = 2, now = { clock })

    private suspend fun ReplyCache<String>.ask(key: String, fresh: Boolean = false, answer: String = "set") =
        get(key, fresh, keep = { it != "error" }) { made++; answer }

    @Test fun `the same ask gets the same set, until it is old or they want new ones`() = runBlocking {
        val c = cache()
        c.ask("a"); c.ask("a")
        assertEquals(1, made)
        c.ask("a", fresh = true)
        assertEquals(2, made)
        clock = 100
        c.ask("a")
        assertEquals(3, made)
    }

    @Test fun `a set still being written is waited for, not written again`() = runBlocking {
        val c = cache()
        val gate = CompletableDeferred<String>()
        val one = async(Dispatchers.Unconfined) { c.get("a", false, { true }) { made++; gate.await() } }
        val two = async(Dispatchers.Unconfined) { c.get("a", false, { true }) { made++; gate.await() } }
        gate.complete("set")
        assertEquals("set", one.await()); assertEquals("set", two.await())
        assertEquals(1, made)
    }

    @Test fun `errors, used sets and the oldest of too many are forgotten`() = runBlocking {
        val c = cache()
        c.ask("a", answer = "error"); c.ask("a")
        assertEquals(2, made)
        c.drop { it == "set" }
        c.ask("a")
        assertEquals(3, made)
        c.ask("b"); c.ask("c"); c.ask("a")
        assertEquals(6, made)
    }
}
