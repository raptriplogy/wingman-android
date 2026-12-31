package com.wingman.app.ui

import android.animation.ValueAnimator
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.wingman.app.core.Coach
import com.wingman.app.core.CoachPicture
import com.wingman.app.core.CoachStore
import com.wingman.app.core.Prefs
import com.wingman.app.core.Reports
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * One chat with Ask Wingman. The person's messages are bubbles on the right; Wingman's answers are plain text on the page,
 * and each message it wrote for them is a white card that copies with one tap, because that is what people come for.
 * The chat itself, and a message on its way, belong to core/Coach: closing this screen loses nothing.
 */
class CoachActivity : AppCompatActivity() {
    companion object {
        private const val EXTRA_CHAT = "chat"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_PICS = "pics"
        private const val EXTRA_MINE = "mine"
        private const val EXTRA_PICK = "pick"
        private const val SHOWN = 60
        /** [pick] opens the photos right away, for screenshots of the person's own profile ([mine]) or somebody else's. */
        fun open(ctx: Context, chat: String? = null, text: String? = null, pick: Boolean = false, mine: Boolean = false) =
            ctx.startActivity(Intent(ctx, CoachActivity::class.java).putExtra(EXTRA_CHAT, chat).putExtra(EXTRA_TEXT, text)
                .putExtra(EXTRA_PICK, pick).putExtra(EXTRA_MINE, mine))
    }

    private val store get() = Coach.store
    private var chat: CoachStore.Chat? = null
    private var shown = SHOWN
    private var wasWriting = false
    private var copied: Runnable? = null

    private lateinit var title: TextView
    private lateinit var more: ImageView
    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout
    private lateinit var box: EditText
    private lateinit var send: ImageView
    private lateinit var foot: TextView
    private lateinit var add: ImageView
    private lateinit var tray: LinearLayout                 // the screenshots picked for the next message, and whose they are
    private val pics = mutableListOf<String>()
    private var mine = false
    private var adding = false
    private val thumbs = object : LruCache<String, Bitmap>(24) {}
    private val picker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(CoachStore.MAX_PICTURES)) { picked(it) }
    private val redraw = { draw() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(Design.bg(context)) }

        // ---- back, what this chat is about, its menu
        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, dp(8), 0) }
        bar.addView(iconButton(Icon.BACK, "Back") { onBackPressedDispatcher.onBackPressed() }, LinearLayout.LayoutParams(dp(48), dp(48)))
        title = Design.title(this, "", Design.T_TITLE).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END; ViewCompat.setAccessibilityHeading(this, true) }
        bar.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(4); marginEnd = dp(4) })
        more = iconButton(Icon.MORE, "More") { menu() }
        bar.addView(more, LinearLayout.LayoutParams(dp(48), dp(48)))
        root.addView(bar, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2); bottomMargin = dp(2) })

        // ---- the chat
        val e = Design.shapes().edge
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(e), dp(8), dp(e), dp(24)) }
        scroll = ScrollView(this).apply {
            addView(list); isVerticalScrollBarEnabled = false; isFillViewport = true
            // the keyboard came up or the box grew: what was at the bottom stays in view
            addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
                val lost = (oldBottom - oldTop) - (bottom - top)
                if (lost > 0 && list.height - (scrollY + bottom - top + lost) < dp(48)) post { scrollTo(0, list.height) }
            }
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // ---- the box
        root.addView(View(this).apply { setBackgroundColor(Design.outline(context)) }, LinearLayout.LayoutParams(-1, dp(1)))
        tray = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0); visibility = View.GONE }
        root.addView(tray, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; setPadding(dp(if (Prefs.chatPicturesOn) 8 else 16), dp(10), dp(12), 0) }
        add = iconButton(Icon.PHOTO, "Add screenshots") { pick() }
        if (Prefs.chatPicturesOn) line.addView(add, LinearLayout.LayoutParams(dp(48), dp(52)).apply { marginEnd = dp(4) })
        box = EditText(this).apply {
            styleInput()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            maxLines = 6
            doAfterTextChanged { drawBox() }
        }
        line.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        send = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER; contentDescription = "Send"
            isClickable = true; isFocusable = true
            setOnClickListener { submit() }
        }
        line.addView(send, LinearLayout.LayoutParams(dp(52), dp(52)))
        root.addView(line, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        foot = Design.body(this, "", Design.T_LABEL).apply { setPadding(dp(20), dp(6), dp(20), dp(10)) }
        root.addView(foot, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }

        val id = savedInstanceState?.getString(EXTRA_CHAT) ?: intent.getStringExtra(EXTRA_CHAT)
        box.setText(savedInstanceState?.getString(EXTRA_TEXT) ?: intent.getStringExtra(EXTRA_TEXT).orEmpty())
        box.setSelection(box.text.length)
        savedInstanceState?.getStringArrayList(EXTRA_PICS)?.let { pics += it }
        mine = savedInstanceState?.getBoolean(EXTRA_MINE) ?: intent.getBooleanExtra(EXTRA_MINE, false)
        val pickNow = savedInstanceState == null && intent.getBooleanExtra(EXTRA_PICK, false)
        if (pickNow) pick()
        else if (id == null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
            box.requestFocus()
        }
        store.watch(redraw)
        lifecycleScope.launch {
            store.load()
            chat = store.chat(id)
            if (id != null && chat == null) { finish(); return@launch }      // deleted, or another account's
            wasWriting = chat?.writing == true
            draw(); drawTray()
            toEnd()
        }
    }

    override fun onDestroy() { store.unwatch(redraw); super.onDestroy() }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(EXTRA_CHAT, chat?.id ?: intent.getStringExtra(EXTRA_CHAT))
        outState.putString(EXTRA_TEXT, box.text.toString())
        outState.putStringArrayList(EXTRA_PICS, ArrayList(pics)); outState.putBoolean(EXTRA_MINE, mine)
    }

    override fun onResume() {
        super.onResume()
        val c = chat ?: return drawBox()
        if (c.gone) return finish()             // deleted from its notes
        draw()                                  // back from recharging or signing in
        if (Voxtale.signedIn()) lifecycleScope.launch {
            store.load()
            if (chat === c && store.chat(c.id) == null) finish()        // somebody else signed in: this chat isn't theirs
        }
    }

    // ---------------------------------------------------------------- screenshots

    private fun room() = CoachStore.MAX_PICTURES - pics.size - chat?.pending?.pics.orEmpty().size

    private fun pick() {
        if (!Voxtale.signedIn()) return signIn()
        if (adding) return
        if (room() <= 0) return Toast.makeText(this, "Up to ${CoachStore.MAX_PICTURES} screenshots in one message", Toast.LENGTH_SHORT).show()
        // a phone without any app to pick a picture with
        runCatching { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
            .onFailure { Toast.makeText(this, "Couldn't open your photos", Toast.LENGTH_SHORT).show() }
    }

    private fun picked(uris: List<Uri>) {
        if (uris.isEmpty()) return
        adding = true; drawBox()
        lifecycleScope.launch {
            store.load()                        // Android may have closed Wingman while the photos were open
            var failed = false
            uris.take(room().coerceAtLeast(0)).forEach { uri ->
                val name = withContext(Dispatchers.Default) { CoachPicture.jpeg(contentResolver, uri) }?.let { store.keep(it) }
                if (name == null) failed = true else pics += name
            }
            adding = false
            val said = when {
                failed -> "Couldn't open that picture. Try another one."
                uris.size > 1 && room() <= 0 && uris.size > pics.size -> "Up to ${CoachStore.MAX_PICTURES} screenshots in one message"
                else -> null
            }
            said?.let { Toast.makeText(this@CoachActivity, it, Toast.LENGTH_LONG).show() }
            drawTray(); drawBox()
        }
    }

    /** The picked screenshots above the box, each with a way to take it off, and whose profile it is: only the person can tell. */
    private fun drawTray() {
        tray.removeAllViews()
        tray.visibility = if (pics.isEmpty()) View.GONE else View.VISIBLE
        if (pics.isEmpty()) return
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        pics.toList().forEachIndexed { i, name ->
            val f = FrameLayout(this)
            f.addView(thumb(name, 56, 72, "Screenshot ${i + 1}"), FrameLayout.LayoutParams(dp(56), dp(72)).apply { topMargin = dp(8) })
            // the round mark is small, its touch area is not
            f.addView(FrameLayout(this).apply {
                contentDescription = "Remove screenshot ${i + 1}"; isClickable = true; isFocusable = true
                setOnClickListener { pics.remove(name); store.drop(name); drawTray(); drawBox() }
                addView(ImageView(context).apply {
                    setImageDrawable(IconDrawable(context, Icon.CLOSE, Design.bg(context), 12)); scaleType = ImageView.ScaleType.CENTER
                    background = Design.rounded(Design.text(context), dp(11).toFloat())
                }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP or Gravity.END).apply { marginEnd = dp(6) })
            }, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END))
            row.addView(f, LinearLayout.LayoutParams(dp(72), dp(80)))
        }
        tray.addView(row)
        val whose = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Someone else's" to false, "My own profile" to true).forEachIndexed { i, (label, own) ->
            val on = mine == own
            whose.addView(TextView(this).apply {
                text = label; textSize = Design.T_SMALL; typeface = Design.font(600); gravity = Gravity.CENTER; minHeight = dp(48)
                setTextColor(if (on) Design.pinkText(context) else Design.textDim(context)); setPadding(dp(12), dp(6), dp(12), dp(6))
                val r = dp(24).toFloat()
                background = Design.pressable(context, Design.rounded(if (on) Design.tint(context) else Design.bg(context), r, if (on) Design.accent(context) else Design.outlineStrong(context), dp(1)), r)
                isClickable = true; isFocusable = true; isSelected = on
                ViewCompat.setStateDescription(this, if (on) "Selected" else "Not selected")
                setOnClickListener { if (mine != own) { mine = own; drawTray(); drawBox() } }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) marginStart = dp(8) })
        }
        tray.addView(whose, tray.lp(8))
    }

    private fun thumb(name: String, w: Int, h: Int, label: String) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; contentDescription = label
        background = Design.rounded(Design.tint(context), dp(12).toFloat()); clipToOutline = true
        layoutParams = LinearLayout.LayoutParams(dp(w), dp(h))
        val key = "$name $w"
        thumbs.get(key)?.let { setImageBitmap(it) } ?: store.picture(name)?.let { file ->
            lifecycleScope.launch {
                val b = withContext(Dispatchers.IO) { CoachPicture.thumb(file, dp(w)) } ?: return@launch
                thumbs.put(key, b); setImageBitmap(b)
            }
        }
    }

    // ---------------------------------------------------------------- sending

    /** What the box says; with only screenshots in it, the question they stand for. */
    private fun words() = box.text.toString().trim().ifEmpty { stands() }
    private fun stands() = if (pics.isEmpty()) "" else if (mine) "Review my profile" else "What should I say?"

    private fun submit() {
        val text = words()
        if (adding || text.isEmpty() || text.length > CoachStore.MAX_MESSAGE || chat?.writing == true) return
        val c = chat ?: store.create() ?: run {
            if (!Voxtale.signedIn()) signIn() else lifecycleScope.launch { store.load() }
            return
        }
        chat = c
        if (store.send(c, text, pics.toList(), mine) == null) return
        pics.clear(); mine = false; drawTray()
        box.setText("")
        toEnd()
    }

    private fun signIn() = startActivity(Intent(this, SignInActivity::class.java).putExtra(SignInActivity.EXTRA_GOOGLE, true))

    // ---------------------------------------------------------------- drawing

    private fun draw() {
        if (isDestroyed) return
        val c = chat
        title.text = c?.title?.ifBlank { null } ?: "Ask Wingman"
        more.visibility = if (c == null) View.INVISIBLE else View.VISIBLE
        copied?.let { list.removeCallbacks(it) }; copied = null
        list.removeAllViews()
        if (c == null || c.lines.isEmpty() && c.pending == null) empty() else {
            val from = (c.lines.size - shown).coerceAtLeast(0)
            if (from > 0) list.addView(Design.ghostButton(this, "Show earlier") {
                val below = list.height - scroll.scrollY
                shown += SHOWN; draw()
                scroll.post { scroll.scrollTo(0, list.height - below) }
            }, list.lp())
            c.lines.drop(from).forEach { l -> if (l.me) said(l.text, l.pics) else answer(c, l) }
            c.pending?.let { p ->
                said(p.text, p.pics)
                if (c.writing) writing() else failed(c, p)
            }
        }
        drawBox()
        val writing = c?.writing == true
        if (wasWriting && !writing) {
            val said = c?.lines?.lastOrNull()?.takeIf { !it.me && c.pending == null }
            @Suppress("DEPRECATION") list.announceForAccessibility(said?.let { "Wingman: " + it.text } ?: c?.pending?.error ?: "")
            toAnswer()
        }
        wasWriting = writing
    }

    private fun empty() {
        list.addView(Design.title(this, "What's going on?", Design.T_HEADLINE), list.lp(24))
        list.body("Say what happened, or paste the chat. You get an honest opinion and a message you can send.")
        if (Prefs.chatPicturesOn) list.body("Or add screenshots: a profile or post you want to reply to, or your own profile for a score and what to change.")
        list.addView(Design.body(this, "Wingman is an AI and can be wrong. This chat is stored only on this phone, and sent to the AI to answer.", Design.T_SMALL), list.lp(16))
    }

    private fun said(text: String, pics: List<String>) {
        if (pics.isNotEmpty()) list.addView(LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            pics.forEachIndexed { i, name -> addView(thumb(name, 88, 132, "Screenshot ${i + 1}").apply { if (i > 0) (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6) }) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.END; topMargin = dp(20) })
        list.addView(TextView(this).apply {
            this.text = text; textSize = Design.T_BODY; setTextColor(Design.text(context)); setLineSpacing(0f, Design.lineMult())
            setTextIsSelectable(true)
            background = Design.rounded(Design.tint(context), dp(18).toFloat())
            setPadding(dp(16), dp(10), dp(16), dp(10))
            maxWidth = (resources.displayMetrics.widthPixels * 0.8f).toInt()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { gravity = Gravity.END; topMargin = dp(if (pics.isEmpty()) 20 else 6) })
    }

    private fun answer(c: CoachStore.Chat, l: CoachStore.Line) {
        if (l.score > 0) list.addView(Design.title(this, "${l.score} out of 10", Design.T_HEADLINE), list.lp(20))
        list.addView(TextView(this).apply {
            text = l.text; textSize = Design.T_BODY; setTextColor(Design.text(context)); setLineSpacing(0f, 1.35f)
            setTextIsSelectable(true)
        }, list.lp(if (l.score > 0) 4 else 20))
        if (l.fixes.isNotEmpty()) {
            list.addView(label("What to change"), list.lp(16))
            l.fixes.forEachIndexed { i, fix ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                fun part(s: String, color: Int) = TextView(this).apply { text = s; textSize = Design.T_BODY; setTextColor(color); setLineSpacing(0f, 1.3f) }
                row.addView(part("${i + 1}.", Design.textDim(this)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
                row.addView(part(fix, Design.text(this)).apply { setTextIsSelectable(true) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                list.addView(row, list.lp(6))
            }
        }
        if (l.score > 0 && l.drafts.isNotEmpty()) list.addView(label(if (l.drafts.size == 1) "A new bio" else "New bios"), list.lp(16))
        l.drafts.forEachIndexed { i, d -> draft(d, if (i == 0) 14 else 8) }
        if (l.reported) list.addView(Design.body(this, "Reported. Thank you.", Design.T_LABEL), list.lp(8))
        else list.addView(iconButton(Icon.FLAG, "Report this answer", Design.textDim(this), 18) { report(c, l) },
            // the icon, not its touch area, lines up with the text
            LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = -dp(15) })
    }

    private fun label(s: String) = TextView(this).apply {
        text = s; textSize = Design.T_SMALL; typeface = Design.font(600); setTextColor(Design.text(context)); ViewCompat.setAccessibilityHeading(this, true)
    }

    /** A message to send: the whole card copies it. */
    private fun draft(text: String, top: Int) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(12), dp(12)); minimumHeight = dp(56)
            background = Design.pressable(context, Design.cardBackground(context, radiusDp = 16), dp(16).toFloat())
            contentDescription = "Copy: $text"
            isClickable = true; isFocusable = true
        }
        card.addView(TextView(this).apply {
            this.text = text; textSize = Design.T_BODY; setTextColor(Design.text(context)); setLineSpacing(0f, Design.lineMult())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
        val icon = ImageView(this)
        val label = TextView(this).apply { textSize = Design.T_SMALL; typeface = Design.font(600) }
        fun paint(done: Boolean) {
            val color = if (done) Design.goodText(this) else Design.pinkText(this)
            icon.setImageDrawable(IconDrawable(this, if (done) Icon.CHECK else Icon.COPY, color, 18))
            label.text = if (done) "Copied" else "Copy"; label.setTextColor(color)
        }
        paint(false)
        card.addView(icon, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(6) })
        card.addView(label)
        card.setOnClickListener {
            // the label tells Wingman's keyboard this is its own text, not a message to answer (WingmanPanel)
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Wingman reply", text))
            copied?.let { r -> list.removeCallbacks(r); r.run() }
            paint(true)
            copied = Runnable { paint(false); copied = null }.also { r -> list.postDelayed(r, 2_000) }
        }
        list.addView(card, list.lp(top))
    }

    private fun writing() {
        val moving = ValueAnimator.areAnimatorsEnabled()
        val v = if (moving) TypingDots(this, Design.pinkText(this)) else Design.body(this, "Wingman is writing", Design.T_SMALL)
        v.contentDescription = "Wingman is writing"
        list.addView(v, list.lpWrap(20))
    }

    private fun failed(c: CoachStore.Chat, p: CoachStore.Pending) {
        // recharged or signed in since: only the message is left to send again
        val need = when {
            p.need == "recharge" && Prefs.balance >= (if (p.pics.isEmpty()) 1 else Prefs.chatPictureCost) -> ""
            p.need == "signin" && Voxtale.signedIn() -> ""
            else -> p.need
        }
        list.addView(TextView(this).apply {
            text = if (need.isEmpty() && p.need.isNotEmpty()) "Not sent yet." else p.error ?: "Not sent."
            textSize = Design.T_SMALL; setTextColor(if (p.need.isEmpty()) Design.dangerText(context) else Design.textDim(context))
            setLineSpacing(0f, 1.2f); gravity = Gravity.END
        }, list.lp(8))
        list.addView(when (need) {
            "recharge" -> Design.primaryButton(this, "Recharge") {
                startActivity(Intent(this, PlansActivity::class.java).putExtra(PlansActivity.EXTRA_SOURCE, "ask"))
            }
            "signin" -> googleButton { signIn() }
            "update" -> Design.primaryButton(this, "Update Wingman") { startActivity(Intent(this, UpdateRequiredActivity::class.java)) }
            else -> Design.tonalButton(this, "Try again") { store.retry(c); toEnd() }
        }, list.lp(12))
        list.addView(Design.ghostButton(this, "Edit message") {
            val typed = box.text.toString().trim()
            val old = store.takeBack(c) ?: return@ghostButton
            if (old.pics.isNotEmpty()) { pics.addAll(0, old.pics); mine = old.mine }
            drawTray()
            if (c.lines.isEmpty()) { chat = null; intent.removeExtra(EXTRA_CHAT); draw() }
            box.setText(listOf(old.text, typed).filter { it.isNotEmpty() }.joinToString("\n"))
            box.setSelection(box.text.length); box.requestFocus()
        }, list.lp(4))
    }

    /** The send button, and the line under the box: the price, or that the message is too long. */
    private fun drawBox() {
        val text = words()
        val long = text.length > CoachStore.MAX_MESSAGE
        val can = text.isNotEmpty() && !long && !adding && chat?.writing != true
        send.isEnabled = can
        send.setImageDrawable(IconDrawable(this, Icon.SEND, if (can) Design.onAccent(this) else Design.textDim(this), 22))
        send.background = Design.pressable(this, Design.rounded(if (can) Design.accent(this) else Design.tint(this), dp(26).toFloat()), dp(26).toFloat())
        box.hint = if (pics.isNotEmpty()) stands() else if (chat == null) "Paste the chat or type" else "Say more"
        foot.text = when {
            long -> "Too long: ${"%,d".format(text.length)} letters. Keep it under ${"%,d".format(CoachStore.MAX_MESSAGE)}."
            adding -> "Adding"
            !Voxtale.signedIn() -> "Each answer uses 1 reply"
            // a message that failed goes along with the next one, its screenshots too
            Prefs.chatPictureCost > 1 && (pics.isNotEmpty() || chat?.pending?.pics?.isNotEmpty() == true) ->
                "With screenshots this uses ${Prefs.chatPictureCost} replies · ${"%,d".format(Prefs.balance)} left"
            else -> "Each answer uses 1 reply · ${"%,d".format(Prefs.balance)} left"
        }
        foot.setTextColor(if (long) Design.dangerText(this) else Design.textDim(this))
    }

    private fun toEnd() { scroll.post { scroll.post { scroll.scrollTo(0, list.height) } } }

    /** The new answer from its first line, when it is taller than the screen; otherwise the end of the chat. */
    private fun toAnswer() {
        scroll.post { scroll.post {
            val start = (list.childCount - 1 downTo 0).map { list.getChildAt(it) }.firstOrNull { (it.layoutParams as LinearLayout.LayoutParams).gravity == Gravity.END }
            val end = (list.height - scroll.height).coerceAtLeast(0)
            val y = minOf(end, (start?.bottom ?: end))
            if (ValueAnimator.areAnimatorsEnabled()) scroll.smoothScrollTo(0, y) else scroll.scrollTo(0, y)
        } }
    }

    // ---------------------------------------------------------------- menu, report

    private fun menu() {
        val c = chat ?: return
        PopupMenu(this, more, Gravity.END).apply {
            menu.add(0, 1, 0, "What Wingman remembers")
            menu.add(0, 2, 1, "Delete this chat")
            setOnMenuItemClickListener {
                if (it.itemId == 1) CoachMemoryActivity.open(this@CoachActivity, c.id) else askDeleteChat(c) { finish() }
                true
            }
        }.show()
    }

    private fun report(c: CoachStore.Chat, l: CoachStore.Line) {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(12), dp(8), 0) }
        col.addView(Design.body(this, "A copy of this answer is sent to Wingman's team, not your message, screenshots or the rest of the chat.", Design.T_SMALL)
            .apply { setPadding(dp(16), 0, dp(16), dp(8)) }, col.lp())
        val d = MaterialAlertDialogBuilder(this).setTitle("What's wrong with it?").setView(ScrollView(this).apply { addView(col) }).setNegativeButton("Cancel", null).create()
        listOf("Offensive or sexual", "Harmful or dangerous", "Wrong or misleading", "Something else").forEach { why ->
            col.row(why, chevron = false) {
                d.dismiss()
                store.reported(c, l)
                Coach.report("Ask Wingman: $why", listOf(l.text) + l.fixes + l.drafts)
            }
        }
        d.show()
    }

    private fun iconButton(icon: Icon, label: String, color: Int = Design.text(this), size: Int = 24, onClick: () -> Unit) = ImageView(this).apply {
        setImageDrawable(IconDrawable(context, icon, color, size)); scaleType = ImageView.ScaleType.CENTER
        contentDescription = label
        background = RippleDrawable(ColorStateList.valueOf((Design.text(context) and 0x00FFFFFF) or 0x1F000000), null, null).apply { radius = dp(24) }
        isClickable = true; isFocusable = true
        setOnClickListener { onClick() }
    }
}

/** Asked from the chat's menu and from its notes. */
fun Context.askDeleteChat(c: CoachStore.Chat, then: () -> Unit) =
    confirm("Delete this chat?", "The messages, screenshots and what Wingman remembers from them are deleted from this phone. It can't be undone.", "Delete") {
        Coach.store.delete(c)
        Toast.makeText(this, "Deleted", Toast.LENGTH_SHORT).show()
        then()
    }
