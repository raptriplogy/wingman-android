package com.wingman.app.style

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.EditText
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wingman.app.core.Prefs
import com.wingman.app.core.ReplyEngine
import com.wingman.app.ui.body
import com.wingman.app.ui.button
import com.wingman.app.ui.column
import com.wingman.app.ui.field
import com.wingman.app.ui.h1
import com.wingman.app.ui.note
import com.wingman.app.ui.pickWriteAs
import com.wingman.app.ui.row
import com.wingman.app.ui.writeAsLabel
import com.wingman.app.ui.section
import com.wingman.app.ui.setScrollContent
import com.wingman.app.ui.status
import com.wingman.app.ui.Design
import com.wingman.app.ui.confirm
import com.wingman.app.ui.dp
import com.wingman.app.ui.group
import com.wingman.app.ui.lp
import com.wingman.app.ui.switchRow
import com.wingman.app.ui.textButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** "Learn my style": import your own past messages and build a short style profile. A WhatsApp "Export chat" can also be
 *  shared straight here (the manifest's SEND filter): the file is read, the user says which sender they are, and the
 *  profile is built. */
class StyleActivity : AppCompatActivity() {

    private lateinit var nameBox: EditText
    private lateinit var pasteBox: EditText
    private lateinit var profileBox: EditText
    private lateinit var countText: TextView
    private lateinit var writeAsText: TextView

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importExport(uri)
    }

    private lateinit var people: android.widget.LinearLayout
    private lateinit var who: android.widget.LinearLayout       // "Which one is you?", on the page, only when it can't be told
    private var pasteOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val col = column()
        setScrollContent(col, back = true)

        col.h1("Learn my style")
        col.body("People text different people differently. Share a chat and Wingman learns how you text that person, " +
            "so replies to them sound like you.")
        col.note("What Wingman learns from a chat is only used for that person. With someone new, it uses just your typing " +
            "habits, never lines from another chat.")
        col.group(20).switchRow("Use my style in replies", null, Prefs.styleEnabled) { Prefs.styleEnabled = it }

        who = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        col.addView(who, col.lp(0))

        // ---------------------------------------------------------------- whose chats
        col.section("Whose chats I learned from")
        people = col.group(12)
        col.addView(Design.primaryButton(this, "Add a WhatsApp chat") { addChat() }, col.lp(16))
        col.note("In WhatsApp: open the chat, ⋮ > More > Export chat > Without media, then pick Wingman. " +
            "Only your own messages are kept, and only on this phone.")
        nameBox = col.field("Your name as it shows in the chat (leave blank and Wingman works it out)", Prefs.myName, "e.g. Raman")
        countText = col.status()
        renderPeople()

        // ---------------------------------------------------------------- general style
        col.section("Your general style")
        col.note("Only your typing habits (spelling, short forms, emoji, message length), used with people Wingman doesn't know " +
            "yet. Never names or lines from a chat; chats that look like a partner's are left out. You can edit it.")
        profileBox = col.field("How you text", Prefs.styleProfile, "Tap Build to write it", multiline = true)
        val buttons = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.HORIZONTAL }
        buttons.addView(Design.tonalButton(this, "Build") { buildProfile() },
            android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        buttons.addView(Design.ghostButton(this, "Save") { Prefs.styleProfile = profileBox.text.toString(); toast("Saved") },
            android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        col.addView(buttons, col.lp(12))

        // pasting messages: a quieter way in, folded until asked for
        val pasteWrap = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; visibility = android.view.View.GONE }
        col.textButton("Paste messages instead") {
            pasteOpen = !pasteOpen
            pasteWrap.visibility = if (pasteOpen) android.view.View.VISIBLE else android.view.View.GONE
        }
        col.addView(pasteWrap, col.lp(0))
        pasteBox = pasteWrap.field("Your own messages, one per line", "", "haan bhai done 👍\nkal milte hai office ke baad", multiline = true)
        pasteWrap.button("Add these messages") {
            val lines = pasteBox.text.toString().lines().map { it.trim() }.filter { it.length >= 2 }
            if (lines.isEmpty()) return@button
            StyleChats.add(StyleChats.PASTED, "", false, lines)
            pasteBox.setText("")
            renderPeople()
            toast("Added ${lines.size} messages")
        }

        col.section("How replies talk about you")
        col.note("Hindi and Hinglish verbs change with who is speaking: \u201ckar rahi hu\u201d or \u201ckar raha hu\u201d. Wingman reads it from your messages, or you can set it.")
        writeAsText = col.status()
        col.button("Change") { pickWriteAs { refreshWriteAs() } }
        refreshWriteAs()

        col.textButton("Delete all style data") {
            confirm("Delete all style data?", "Every shared chat and your style profile are removed from this phone.", "Delete") {
                StyleChats.clear(); Prefs.styleProfile = ""; profileBox.setText(""); renderPeople()
            }
        }.apply { setTextColor(Design.dangerText(this@StyleActivity)) }

        if (savedInstanceState == null) takeShared(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        takeShared(intent)
    }

    /** A chat shared from WhatsApp's Export chat: one .txt or .zip (SEND), or the .txt among a few files (SEND_MULTIPLE),
     *  or the chat's text itself. */
    private fun takeShared(i: Intent?) {
        if (i == null || (i.action != Intent.ACTION_SEND && i.action != Intent.ACTION_SEND_MULTIPLE)) return
        val uris: List<Uri> = if (i.action == Intent.ACTION_SEND) listOfNotNull(stream(i)) else streams(i)
        val uri = uris.firstOrNull { val n = displayName(it); n.endsWith(".txt", true) || n.endsWith(".zip", true) } ?: uris.firstOrNull()
        val text = i.getStringExtra(Intent.EXTRA_TEXT)
        when {
            uri != null -> importExport(uri, shared = true)
            !text.isNullOrBlank() -> importText(text)
            else -> toast("Share a chat from WhatsApp: Export chat, then Without media")
        }
    }

    @Suppress("DEPRECATION")
    private fun stream(i: Intent): Uri? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else i.getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION")
    private fun streams(i: Intent): List<Uri> =
        (if (Build.VERSION.SDK_INT >= 33) i.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else i.getParcelableArrayListExtra(Intent.EXTRA_STREAM)).orEmpty()

    private fun addChat() = picker.launch(arrayOf("text/plain", "application/zip", "application/x-zip-compressed", "*/*"))

    /** One row per person: an initial, the name, where and how many of the user's messages, and one of them, in quotes. */
    private fun renderPeople() {
        people.removeAllViews()
        val chats = StyleChats.all()
        countText.visibility = android.view.View.GONE
        if (chats.isEmpty()) {
            people.addView(Design.body(this, "No chats yet. Add one you text a lot in, like a close friend or family.", Design.T_SMALL).apply {
                setPadding(dp(16), dp(16), dp(16), dp(16))
            })
            return
        }
        val fmt = java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault())
        chats.forEach { c -> people.addView(personRow(c, fmt)) }
    }

    private fun personRow(c: StyleChats.Chat, fmt: java.text.SimpleDateFormat): android.view.View {
        val pal = Design.palette(this)
        val row = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL; gravity = android.view.Gravity.TOP
            setPadding(dp(16), dp(14), dp(4), dp(14))
        }
        val special = c.id == "earlier" || c.person == StyleChats.PASTED
        // the person's initial on a soft wash of the accent (a group gets its first two names' initials)
        val initials = if (special) "" else c.person.split(Regex("[\\s,]+")).filter { it.isNotBlank() }
            .take(if (c.isGroup) 2 else 1).joinToString("") { it.take(1).uppercase() }
        val avatar = android.widget.TextView(this).apply {
            text = initials; gravity = android.view.Gravity.CENTER; textSize = 16f
            typeface = Design.font(600); setTextColor(pal.accentText)
            background = android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(pal.tint) }
            if (special) setCompoundDrawablesRelative(null, null, null, null)
            importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        if (special) avatar.background = android.graphics.drawable.LayerDrawable(arrayOf(
            android.graphics.drawable.GradientDrawable().apply { shape = android.graphics.drawable.GradientDrawable.OVAL; setColor(pal.tint) },
            com.wingman.app.ui.IconDrawable(this, if (c.person == StyleChats.PASTED) com.wingman.app.ui.Icon.PEN else com.wingman.app.ui.Icon.SPARK, pal.accentText, 20)
        )).apply { setLayerInset(1, dp(10), dp(10), dp(10), dp(10)) }
        row.addView(avatar, android.widget.LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(14) })

        val texts = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL }
        texts.addView(android.widget.TextView(this).apply {
            text = c.person; textSize = Design.T_BODY; setTextColor(pal.text); typeface = Design.font(600)
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        })
        // WhatsApp is the only source today, so it isn't repeated on every row
        val where = listOfNotNull(c.app.takeIf { it.isNotBlank() && it != "WhatsApp" }, if (c.isGroup) "Group" else null,
            "${c.count} messages", fmt.format(java.util.Date(c.addedAt))).joinToString(" · ")
        texts.addView(android.widget.TextView(this).apply {
            text = where; textSize = Design.T_SMALL; setTextColor(pal.textDim)
        }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2) })
        // one real line of how they text this person: the longest short one reads best
        c.samples.filter { it.length in 8..60 && '\n' !in it }.maxByOrNull { it.length }?.let { line ->
            texts.addView(android.widget.TextView(this).apply {
                text = "\u201c$line\u201d"; textSize = Design.T_SMALL; setTextColor(pal.text)
                setTypeface(Design.font(400), android.graphics.Typeface.ITALIC)
                maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            }, android.widget.LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        row.addView(texts, android.widget.LinearLayout.LayoutParams(0, -2, 1f))

        val remove = android.widget.ImageButton(this).apply {
            setImageDrawable(com.wingman.app.ui.IconDrawable(this@StyleActivity, com.wingman.app.ui.Icon.CLOSE, pal.textDim, 18))
            background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf((pal.text and 0x00FFFFFF) or 0x1A000000), null, null)
            contentDescription = "Remove ${c.person}"
            setOnClickListener {
                confirm("Remove ${c.person}?", "Wingman forgets the ${c.count} messages from this chat. Replies to them use your general style.", "Remove") {
                    StyleChats.remove(c.id); renderPeople()
                }
            }
        }
        row.addView(remove, android.widget.LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = -dp(4) })
        row.contentDescription = "${c.person}, $where"
        return row
    }

    private fun refreshWriteAs() {
        writeAsText.text = "Replies write as: ${writeAsLabel()}"
    }

    private fun importText(text: String) {
        val msgs = WhatsAppExportParser.parse(text)
        if (msgs.isEmpty()) { toast("That doesn't look like a WhatsApp chat. In WhatsApp use Export chat, then Without media"); return }
        chooseMe(msgs, shared = true, fileName = null)
    }

    private fun importExport(uri: Uri, shared: Boolean = false) {
        lifecycleScope.launch {
            val msgs = withContext(Dispatchers.IO) {
                runCatching {
                    val name = displayName(uri)
                    val isZip = name.endsWith(".zip", true) || contentResolver.getType(uri)?.contains("zip") == true
                    contentResolver.openInputStream(uri)!!.use { WhatsAppExportParser.parse(WhatsAppExportParser.readText(it, isZip)) }
                }.getOrElse { emptyList() }
            }
            if (msgs.isEmpty()) { toast("Couldn't read any messages from that file"); return@launch }
            chooseMe(msgs, shared, displayName(uri))
        }
    }

    /** Which sender is the user: told from the chat (StyleChats.meIn); only when it can't be, asked on the page itself. */
    private fun chooseMe(msgs: List<WhatsAppExportParser.Msg>, shared: Boolean, fileName: String?) {
        val typed = nameBox.text.toString().trim()
        val senders = WhatsAppExportParser.senders(msgs)
        who.removeAllViews(); who.visibility = android.view.View.GONE
        val me = StyleChats.meIn(fileName, senders.map { it.first }, typed)
        if (me != null) { nameBox.setText(me); keepMine(msgs, me, shared, fileName); return }
        who.section("Which one is you?")
        who.note("Asked once: next time Wingman knows your name.")
        val list = who.group(12)
        senders.take(12).forEach { (name, n) ->
            list.row(name, "$n messages") {
                who.removeAllViews(); who.visibility = android.view.View.GONE
                nameBox.setText(name)
                keepMine(msgs, name, shared, fileName)
            }
        }
        who.visibility = android.view.View.VISIBLE
        who.post { who.requestRectangleOnScreen(android.graphics.Rect(0, 0, who.width, who.height), false) }
    }

    private fun keepMine(msgs: List<WhatsAppExportParser.Msg>, me: String, shared: Boolean = false, fileName: String? = null) {
        Prefs.myName = me
        val mine = msgs.filter { it.sender == me }.map { it.text.take(300) }.filter { !it.startsWith("http") }
        val (person, group) = StyleChats.personOf(fileName, WhatsAppExportParser.senders(msgs), me)
        StyleChats.add(person, "WhatsApp", group, mine)
        renderPeople()
        refreshWriteAs()
        toast("Learned ${mine.size} of your messages to $person")
        // shared from WhatsApp: finish the job, so one share is all it takes
        if (shared && Prefs.styleSamples.size >= 10) { Prefs.styleEnabled = true; buildProfile() }
    }

    private fun buildProfile() {
        val samples = StyleChats.samplesForProfile()
        if (samples.size < 10) { toast("Add at least 10 of your messages first"); return }
        profileBox.setText("Building…")
        lifecycleScope.launch {
            try {
                val p = ReplyEngine.buildStyleProfile(samples, StyleChats.names())
                profileBox.setText(p)
                Prefs.styleProfile = p
                toast("Style profile saved")
            } catch (e: Exception) {
                profileBox.setText(Prefs.styleProfile)
                toast(e.message ?: "Failed")
            }
        }
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: ""

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()
}
