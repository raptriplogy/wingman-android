package com.wingman.app.ui

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.wingman.app.core.ChatHistory
import com.wingman.app.core.Coach
import com.wingman.app.core.Memory
import com.wingman.app.core.Prefs
import java.text.DateFormat
import java.util.Date

/**
 * "What Wingman knows": everything it learned from use (core/Memory) and the chats auto-reply saved (core/ChatHistory),
 * all kept only on this phone. The person can switch learning off, delete any line, or erase it all.
 */
class KnowsActivity : AppCompatActivity() {

    private lateinit var lines: LinearLayout
    private lateinit var picks: LinearLayout
    private lateinit var saved: Row

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)
        col.h1("What Wingman knows")
        col.body("Wingman learns how you text from the messages you send and the replies you pick, so its replies sound more " +
            "like you over time. It's kept only on this phone: never on our server, never in analytics. A few of your lines go " +
            "to the AI inside a reply request, like the chat does. Uninstalling Wingman deletes all of it.")

        var g = col.group()
        g.switchRow("Learn from my use", "Your sent messages and which replies you pick", Prefs.learnOn) { on ->
            Prefs.learnOn = on
            refresh()
        }

        col.groupLabel("How you text")
        lines = col.group()
        col.note("Wingman shows the AI up to 6 of these, this person's first, so a reply sounds like you. Tap one to delete it.")

        col.groupLabel("What you pick")
        picks = col.group()

        col.groupLabel("Saved chats")
        g = col.group()
        saved = g.row("Forget saved chats", chevron = false) {
            confirm("Forget saved chats?", "Auto-reply keeps the recent messages of each chat on this phone so its replies follow the whole conversation.",
                "Forget") { ChatHistory.clearAll(); toast("Forgotten"); refresh() }
        }

        if (Prefs.chatOn) col.note("Ask Wingman keeps its own notes for each chat: open the chat, then its menu.")
        g = col.group(top = 24)
        g.row("Erase everything Wingman learned", chevron = false, color = Design.dangerText(this)) {
            confirm("Erase everything?", "Your saved messages, what you pick, the saved chats and your Ask Wingman chats are deleted from this phone. " +
                "Your \"Sound like me\" profile stays (change it there).", "Erase") {
                Memory.eraseAll(); Coach.store.eraseAll()
                Prefs.raw().edit().remove("reports").apply()        // copies of reported replies (core/Reports)
                toast("Erased"); refresh()
            }
        }
        refresh()
    }

    private fun refresh() {
        lines.removeAllViews()
        val sent = Memory.sent().asReversed()
        if (sent.isEmpty()) lines.row(if (Prefs.learnOn) "Nothing yet. Wingman learns as you use it." else "Learning is off.", chevron = false)
        val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
        sent.take(40).forEach { s ->
            lines.row(s.text, fmt.format(Date(s.time)), chevron = false) {
                confirm("Delete this line?", s.text, "Delete") { Memory.forgetSent(s.time); refresh() }
            }
        }
        picks.removeAllViews()
        val sum = Memory.summary()
        if (sum.isEmpty()) picks.row("No replies used yet", chevron = false)
        sum.forEach { picks.row(it, chevron = false) }
        val n = ChatHistory.chatCount()
        saved.value = if (n == 0) "None" else if (n == 1) "1 chat" else "$n chats"
        lines.visibility = View.VISIBLE
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}
