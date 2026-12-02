package com.wingman.app.away

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * What auto-reply is doing right now, per chat, for the "What it replied" screens to show live: a message came in and
 * Wingman is waiting, thinking, or typing. The listener service and the screens live in the same process, so this is a
 * plain in-memory flow; nothing is saved (the finished result goes to [AwayLog]).
 */
object AwayLive {
    sealed class Stage {
        /** Waiting [until] (ms) before answering, in case more messages arrive. */
        data class Waiting(val until: Long) : Stage()
        object Thinking : Stage()
        /** Typing [text] from [startedAt] for [durationMs]; [sent] are the earlier parts already sent. */
        data class Typing(val text: String, val startedAt: Long, val durationMs: Long, val sent: List<String>) : Stage()
    }

    data class Live(val app: String, val contact: String, val incoming: String, val since: Long, val stage: Stage, val token: Long)

    private val _state = MutableStateFlow<Map<String, Live>>(emptyMap())
    val state: StateFlow<Map<String, Live>> = _state.asStateFlow()
    private var nextToken = 1L

    fun key(app: String, contact: String) = "$app|$contact"

    /** A new message to answer; returns the token later calls use, so a replaced (cancelled) wait can't clear the new one. */
    @Synchronized
    fun start(app: String, contact: String, incoming: String, until: Long): Long {
        val t = nextToken++
        _state.value = _state.value + (key(app, contact) to Live(app, contact, incoming, System.currentTimeMillis(), Stage.Waiting(until), t))
        return t
    }

    @Synchronized
    fun stage(app: String, contact: String, token: Long, stage: Stage) {
        val k = key(app, contact)
        val cur = _state.value[k] ?: return
        if (cur.token != token) return
        _state.value = _state.value + (k to cur.copy(stage = stage))
    }

    @Synchronized
    fun clear(app: String, contact: String, token: Long) {
        val k = key(app, contact)
        if (_state.value[k]?.token != token) return
        _state.value = _state.value - k
    }

    /** How long to "type" [text] before sending it: quick, but long enough to watch. */
    fun typingMs(text: String): Long = (500L + text.length * 35L).coerceAtMost(2500L)
}
