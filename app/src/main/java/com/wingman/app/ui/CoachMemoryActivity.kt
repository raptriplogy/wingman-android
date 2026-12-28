package com.wingman.app.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wingman.app.core.Coach
import com.wingman.app.core.CoachStore
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Locale

/** "What Wingman remembers" of one Ask Wingman chat: its notes, each deleted with a tap, or all of them at once. */
class CoachMemoryActivity : AppCompatActivity() {
    companion object {
        fun open(ctx: Context, chat: String) = ctx.startActivity(Intent(ctx, CoachMemoryActivity::class.java).putExtra("chat", chat))
    }

    private val store get() = Coach.store
    private lateinit var notes: LinearLayout
    private var chat: CoachStore.Chat? = null
    private val redraw = { draw() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)
        col.h1("What Wingman remembers")
        col.body("Short notes from this chat, so Wingman can follow a long story. Kept only on this phone, and sent to the AI with your next question.")
        notes = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(notes, col.lp())
        store.watch(redraw)
        lifecycleScope.launch {
            store.load()
            chat = store.chat(intent.getStringExtra("chat"))
            if (chat == null) finish() else draw()
        }
    }

    override fun onDestroy() { store.unwatch(redraw); super.onDestroy() }

    private fun draw() {
        val c = chat ?: return
        notes.removeAllViews()
        if (!c.remembers) notes.group(top = 24).row("Nothing yet", "Wingman starts taking notes when a chat gets long.", chevron = false)
        if (c.facts.isNotEmpty()) {
            notes.groupLabel("Notes")
            val g = notes.group()
            c.facts.forEach { f ->
                g.row(f.text, day(f.day), chevron = false) {
                    confirm("Delete this note?", f.text, "Delete") { store.forget(c, f) }
                }
            }
        }
        if (c.recap.isNotBlank()) {
            notes.groupLabel("The story so far")
            notes.group().row(c.recap, chevron = false) {
                confirm("Delete the story so far?", "The notes above stay.", "Delete") { store.forgetRecap(c) }
            }
        }
        if (c.remembers) notes.note("Tap one to delete it.")
        val g = notes.group(top = 24)
        if (c.lines.isNotEmpty()) g.row("Forget everything said so far", "Your messages stay here, but Wingman starts fresh", chevron = false) {
            confirm("Start fresh?", "Wingman forgets its notes and stops using anything said in this chat so far. The messages stay on your phone.", "Forget") { store.forgetAll(c) }
        }
        g.row("Delete this chat", chevron = false, color = Design.dangerText(this)) { askDeleteChat(c) { finish() } }
    }

    private fun day(d: String): String? = runCatching {
        DateFormat.getDateInstance(DateFormat.MEDIUM).format(SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(d)!!)
    }.getOrNull()
}
