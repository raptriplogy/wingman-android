// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.wingman

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings as SysSettings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R

/**
 * ✦ on the toolbar: Wingman's replies take the place of the suggestion strip and the keys, at exactly their height.
 *
 * It is the bubble's reply panel (the app's Classic look, OverlayController) brought into the keyboard: Wingman in a
 * dinner jacket. Aubergine velvet with a rani pink ribbon along the top; the mood in marigold; the three replies dealt
 * as cards you can compare at a glance, each with a marigold send mark; tones as pills, the chosen one rani pink. It has
 * its own dark surface, so it reads the same over a light or a dark keyboard.
 *
 * Tap a reply: it replaces what's in the box (Undo for 5 seconds), one reply is charged, and the keys come back. Every
 * reply shows in full; when they don't fit, the list scrolls. "ABC" (or Back) returns to the keys. When something is typed, the panel opens on Polish: that text three ways (fixed, smoother,
 * shorter or formal), with no chat to read, so it works in any app. "My way" takes it as the instruction instead
 * ("say no, offer Friday").
 * Password boxes and payment apps never open it. The Wingman app does the reading and the AI (WingmanBridge).
 */
object WingmanPanel {
    private val TONES = listOf("Best" to "Mix", "Friendly" to "Warm", "Funny" to "Funny", "Confident" to "Confident",
        "Short" to "Short", "Say no" to "Say no nicely", "Sorry" to "Apologise", "Formal" to "Formal")
    private const val MY_WAY = "__my_way__"
    private const val POLISH = "__polish__"
    private const val TONE_SETTLE_MS = 450L
    private val MONEY = setOf("com.google.android.apps.nbu.paisa.user", "com.phonepe.app", "net.one97.paytm", "in.org.npci.upiapp")

    // Classic, as the bubble's panel draws it
    private const val VELVET_TOP = 0xFF34103F.toInt()
    private const val VELVET = 0xFF200826.toInt()
    private const val CARD = 0xFF45184F.toInt()
    private const val CARD_LOW = 0xFF37123F.toInt()
    private const val CHIP = 0xFF2F0E38.toInt()
    private const val HAIR = 0x24FFFFFF
    private const val RIM = 0x3DFFFFFF
    private const val PINK = 0xFFDB0A70.toInt()
    private const val GOLD = 0xFFFFB400.toInt()
    private const val GOLD_INK = 0xFF26092F.toInt()
    private const val TEXT = 0xFFFFF3F8.toInt()
    private const val DIM = 0xFFD9BBD3.toInt()

    private var panel: View? = null
    // The panel's usual height (the strip and the keys); pulled up by its handle it grows over the app, up to maxH
    private var baseH = 0
    private var maxH = 0

    /** For KeyboardSwitcher.updateInsets: the panel's usual height and its height now, while it's open. The app keeps its
     *  size (the keyboard's top stays where the keys were); only the taller panel takes touches above it. */
    fun heights(): Pair<Int, Int>? = panel?.takeIf { it.parent != null }?.let { baseH to it.height }
    // Back on the panel returns to the keys (Android 13+ sends Back to a callback, not as a key; older ones: LatinIME.onKeyDown)
    private var backCallback: Any? = null
    private var backWindow: android.view.Window? = null
    private var undoChip: View? = null
    private var request = 0
    private val main = Handler(Looper.getMainLooper())

    private var tipShownAt = 0L      // the "Tired of copying?" line: at most every 6 hours

    fun isOpen() = panel?.parent != null

    fun toggle(ime: LatinIME) { if (isOpen()) close() else open(ime) }

    fun close() {
        val p = panel ?: return
        if (Build.VERSION.SDK_INT >= 33) (backCallback as? android.window.OnBackInvokedCallback)?.let {
            runCatching { backWindow?.onBackInvokedDispatcher?.unregisterOnBackInvokedCallback(it) }
        }
        backCallback = null; backWindow = null
        (p.parent as? ViewGroup)?.removeView(p)
        val sw = KeyboardSwitcher.getInstance()
        sw.mainKeyboardView?.visibility = View.VISIBLE
        sw.stripContainer?.visibility = View.VISIBLE
        panel = null
        request++
    }

    private fun blocked(info: EditorInfo?): Boolean = !allowed(info?.packageName, info?.inputType ?: 0)

    /** Wingman opens here: not in password boxes, payment apps or banks (also asked by the strip's "Get replies"). */
    fun allowed(pkg: String?, inputType: Int): Boolean {
        val v = inputType and InputType.TYPE_MASK_VARIATION
        val pw = v == InputType.TYPE_TEXT_VARIATION_PASSWORD || v == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
            v == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD || v == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        return !(pw || pkg in MONEY || pkg?.contains("bank", true) == true)
    }

    /** Sizes and drawing helpers for one panel. */
    private class Kit(val c: Context) {
        val d = c.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()
        fun dp(v: Int) = (v * d).toInt()
        val medium: Typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 500, false) else Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val semibold: Typeface = if (Build.VERSION.SDK_INT >= 28) Typeface.create(Typeface.DEFAULT, 600, false) else Typeface.DEFAULT_BOLD
        val motion = runCatching { SysSettings.Global.getFloat(c.contentResolver, SysSettings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) > 0f

        fun shape(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
            setColor(color); cornerRadius = radius * d
            if (stroke > 0) setStroke(dp(stroke), strokeColor)
        }
        /** A surface that answers a touch with a soft light ripple, clipped to its shape. */
        fun touchable(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0): Drawable =
            RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape(color, radius, stroke, strokeColor), shape(Color.WHITE, radius))
        fun icon(res: Int, tint: Int, size: Int = 20) = ImageView(c).apply {
            setImageResource(res); imageTintList = ColorStateList.valueOf(tint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
        }
        /** A 40dp round icon button (48dp touch area with the row's padding). */
        fun iconButton(res: Int, label: String, click: () -> Unit) = FrameLayout(c).apply {
            contentDescription = label
            background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) })
            addView(icon(res, DIM, 20), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener { click() }
        }
    }

    private fun open(ime: LatinIME) {
        val info = ime.currentInputEditorInfo
        if (blocked(info)) return
        val sw = KeyboardSwitcher.getInstance()
        val wrapper = sw.wrapperView ?: return
        val keys = sw.mainKeyboardView ?: return
        val c = ime as Context
        val k = Kit(c)
        undoChip?.let { (it.parent as? ViewGroup)?.removeView(it) }

        // What they typed first is the instruction ("say no, offer Friday"); the replies replace it
        val ic = ime.currentInputConnection
        val draft = (ic?.getTextBeforeCursor(1000, 0)?.toString().orEmpty() + ic?.getTextAfterCursor(1000, 0)?.toString().orEmpty()).trim()
        // Only a message copied just now: an old copy, or a reply Wingman itself put there, is not what they want answered
        val clip = runCatching {
            c.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf {
                System.currentTimeMillis() - it.description.timestamp < 5 * 60_000L && it.description.label != "Wingman reply"
            }?.getItemAt(0)?.coerceToText(c)?.toString()
        }.getOrNull()
        var clipMine = false      // the copied message is the user's own: only they can tell (the switch in the header)
        // Where the keyboard starts: everything below it in a screenshot is Wingman's, not the chat
        val keyboardTop = IntArray(2).also { (sw.stripContainer?.takeIf { s -> s.isShown } ?: keys).getLocationOnScreen(it) }[1]

        // The panel covers the strip and the keys, their heights together, and keeps clear of the navigation bar
        val stripH = sw.stripContainer?.height?.takeIf { it > 0 } ?: k.dp(40)
        val totalH = keys.height.takeIf { it > 0 }?.plus(stripH) ?: k.dp(300)
        baseH = totalH
        val screenH = c.resources.displayMetrics.heightPixels
        val statusBar = if (Build.VERSION.SDK_INT >= 30)
            wrapper.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.statusBars())?.top ?: k.dp(24) else k.dp(24)
        maxH = maxOf(totalH, minOf((screenH * 0.72f).toInt(), screenH - statusBar - k.dp(56)))
        val nav = if (Build.VERSION.SDK_INT >= 30)
            wrapper.rootWindowInsets?.getInsets(android.view.WindowInsets.Type.navigationBars() or android.view.WindowInsets.Type.tappableElement())?.bottom ?: 0
        else @Suppress("DEPRECATION") (wrapper.rootWindowInsets?.systemWindowInsetBottom ?: 0)

        var tone = if (draft.isNotEmpty()) POLISH else "Mix"
        val cache = HashMap<String, Bundle>()
        lateinit var load: (Boolean) -> Unit
        var toneWait = 0L    // after a tone tap, wait this long before asking: they may be on their way to another tone

        // ---- header: ✦ + the mood (marigold) · refresh · back to the keys
        val spark = k.icon(R.drawable.ic_wm_spark, GOLD, 16)
        val mood = TextView(c).apply {
            textSize = 13f; typeface = k.medium; setTextColor(GOLD); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            letterSpacing = 0.01f
        }
        // after replies to a copied message, in the mood's place: who wrote it. The other side writes new replies.
        val who = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE }
        fun askWhoWrote() {
            mood.text = if (c.resources.configuration.screenWidthDp < 350) "From" else "Copied from"; mood.setTextColor(DIM)
            who.removeAllViews()
            listOf("Them" to false, "Me" to true).forEach { (label, mine) ->
                val on = mine == clipMine
                who.addView(TextView(c).apply {
                    text = label; textSize = 13f; typeface = if (on) k.semibold else k.medium; setTextColor(if (on) Color.WHITE else DIM); maxLines = 1
                    gravity = Gravity.CENTER; minWidth = k.dp(48); setPadding(k.dp(10), 0, k.dp(10), 0)
                    background = k.touchable(if (on) PINK else CHIP, 15f, if (on) 0 else 1, HAIR)
                    contentDescription = (if (mine) "I wrote the copied message" else "They wrote the copied message") + if (on) ", selected" else ""
                    setOnClickListener { if (clipMine != mine) { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); clipMine = mine; cache.clear(); load(false) } }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, k.dp(30)).apply { leftMargin = k.dp(6) })
            }
            who.visibility = View.VISIBLE
        }
        val header = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(k.dp(14), 0, k.dp(4), 0)
            addView(spark)
            addView(mood, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = k.dp(8) })
            addView(who)
            addView(k.iconButton(R.drawable.ic_wm_refresh, "New replies") { cache.remove(tone); load(true) }, LinearLayout.LayoutParams(k.dp(40), k.dp(40)))
            // back to the keys: Gboard's own "ABC" (its emoji and GIF panels), so people already know it
            addView(LinearLayout(c).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
                background = k.touchable(CHIP, 16f, 1, RIM)
                setPadding(k.dp(10), 0, k.dp(12), 0)
                addView(k.icon(R.drawable.ic_wm_keyboard, TEXT, 16), LinearLayout.LayoutParams(k.dp(16), k.dp(16)).apply { rightMargin = k.dp(6) })
                addView(TextView(c).apply { text = "ABC"; textSize = 13f; typeface = k.semibold; setTextColor(TEXT); letterSpacing = 0.04f })
                contentDescription = "Back to the keyboard"
                setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); close() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, k.dp(32)).apply { leftMargin = k.dp(4); rightMargin = k.dp(8) })
        }

        // ---- tones: pills, the chosen one rani pink
        val tones = LinearLayout(c).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(k.dp(12), 0, k.dp(12), 0) }
        fun paintTones() {
            tones.removeAllViews()
            val list = (if (draft.isNotEmpty()) listOf("Polish" to POLISH, "My way" to MY_WAY) else emptyList()) + TONES
            list.forEach { (label, t) ->
                val on = t == tone
                val pill = LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(k.dp(if (t == MY_WAY || t == POLISH) 10 else 14), 0, k.dp(14), 0)
                    background = k.touchable(if (on) PINK else CHIP, 15f, if (on) 0 else 1, HAIR)
                    if (t == MY_WAY || t == POLISH) addView(k.icon(if (t == POLISH) R.drawable.ic_wm_spark else R.drawable.ic_wm_edit,
                        if (on) Color.WHITE else if (t == POLISH) GOLD else DIM, 14), LinearLayout.LayoutParams(k.dp(14), k.dp(14)).apply { rightMargin = k.dp(6) })
                    addView(TextView(c).apply { text = label; textSize = 13f; typeface = if (on) k.semibold else k.medium; setTextColor(if (on) Color.WHITE else DIM); maxLines = 1 })
                    contentDescription = (if (t == POLISH) "Polish what I wrote" else "$label tone") + if (on) ", selected" else ""
                    setOnClickListener { if (tone != t) { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); tone = t; paintTones(); toneWait = TONE_SETTLE_MS; load(false) } }
                }
                tones.addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, k.dp(30)).apply { rightMargin = k.dp(6) })
            }
        }
        val toneScroll = HorizontalScrollView(c).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(tones) }

        // ---- the replies: three cards, each as tall as its words (never cut off); short ones share the space, long ones scroll
        val cards = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL; setPadding(k.dp(10), k.dp(8), k.dp(10), k.dp(10)) }
        val cardScroll = ScrollView(c).apply {
            isFillViewport = true; overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(k.dp(28))     // a soft fade where there's more below
            addView(cards, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val ribbon = View(c).apply { setBackgroundColor(PINK) }
        // ---- the handle: drag up for a taller panel (long replies, emails), down to go back; a tap switches between the two
        val grip = View(c).apply { background = k.shape(0x66FFFFFF, 2f) }
        val handle = FrameLayout(c).apply {
            contentDescription = "Make the replies taller or shorter"
            addView(grip, FrameLayout.LayoutParams(k.dp(36), k.dp(4), Gravity.CENTER))
        }
        val root = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(VELVET_TOP, VELVET))
            isClickable = true
            setPadding(0, 0, 0, nav)
            addView(ribbon, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, k.dp(3)))
            addView(handle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, k.dp(14)))
            addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, k.dp(40)))
            addView(toneScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, k.dp(34)))
            addView(cardScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        // Taller: rounded top corners, so it reads as a sheet over the chat. Every height change re-lays out the keyboard
        // window, and Android asks for the insets again (KeyboardSwitcher.updateInsets).
        val flat = root.background
        fun setHeight(h: Int) {
            val lp = root.layoutParams ?: return
            lp.height = h.coerceIn(baseH, maxH)
            root.layoutParams = lp
            root.background = if (lp.height > baseH) GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(VELVET_TOP, VELVET)).apply {
                val r = k.dp(18).toFloat(); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            } else flat
            ribbon.visibility = if (lp.height > baseH) View.INVISIBLE else View.VISIBLE
            // at the usual height short replies share the space; taller, each card keeps its own height, from the top
            cardScroll.isFillViewport = lp.height <= baseH
        }
        fun settle(to: Int) {
            val from = root.layoutParams?.height ?: return
            if (!k.motion || from == to) { setHeight(to); return }
            android.animation.ValueAnimator.ofInt(from, to).apply {
                duration = 220; interpolator = android.view.animation.DecelerateInterpolator(2f)
                addUpdateListener { setHeight(it.animatedValue as Int) }
            }.start()
        }
        val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop
        var downY = 0f; var startH = 0; var dragging = false
        @Suppress("ClickableViewAccessibility")
        handle.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> { downY = e.rawY; startH = root.height; dragging = false; true }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dy = downY - e.rawY
                    if (!dragging && kotlin.math.abs(dy) > slop) dragging = true
                    if (dragging) setHeight((startH + dy).toInt())
                    true
                }
                android.view.MotionEvent.ACTION_UP -> {
                    val h = root.height
                    when {
                        !dragging -> { v.performClick(); settle(if (h > baseH) baseH else maxH) }
                        h - startH > k.dp(24) -> settle(maxH)              // pulled up: all the way
                        startH - h > k.dp(24) -> settle(baseH)             // pulled down: back to the keyboard's height
                        else -> settle(if (h > (baseH + maxH) / 2) maxH else baseH)
                    }
                    true
                }
                android.view.MotionEvent.ACTION_CANCEL -> { settle(if (root.height > (baseH + maxH) / 2) maxH else baseH); true }
                else -> false
            }
        }
        handle.setOnClickListener { }

        var wroteFromNote = false     // Polish found a note ("politely say no"), not a draft, and wrote replies from it
        fun setMood(m: String?, loading: Boolean = false) {
            who.visibility = View.GONE
            val text = when {
                loading && tone == POLISH -> "Working on what you wrote…"
                tone == POLISH && wroteFromNote -> "From your note" + (m?.let { ": $it" } ?: "")
                loading && draft.isNotEmpty() && tone == MY_WAY -> "Writing it your way…"
                tone == POLISH -> "Polished" + (m?.let { ": $it" } ?: "")
                loading -> "Reading the chat…"
                tone == MY_WAY && draft.isNotEmpty() -> "Your way: “${draft.take(28)}”" + (m?.let { " · $it" } ?: "")
                else -> m ?: "Tap a reply to use it"
            }
            mood.text = text
            mood.setTextColor(if (loading) DIM else GOLD)
            spark.imageTintList = ColorStateList.valueOf(if (loading) DIM else GOLD)
        }

        /** One reply: the words, as many lines as fit, and the marigold send mark. The whole card is the button. */
        fun replyCard(text: String, label: String? = null, onUse: () -> Unit) = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = k.touchable(CARD, 16f, 1, HAIR)
            setPadding(k.dp(14), k.dp(10), k.dp(8), k.dp(10))
            minimumHeight = k.dp(56)
            val words = TextView(c).apply {
                this.text = text; textSize = 15.5f; setTextColor(TEXT); setLineSpacing(0f, 1.12f)
                gravity = Gravity.CENTER_VERTICAL
            }
            if (label == null) addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            else addView(LinearLayout(c).apply {
                // Polish: which version this is, small and gold above the words
                orientation = LinearLayout.VERTICAL
                addView(TextView(c).apply { this.text = label.uppercase(); textSize = 10.5f; typeface = k.semibold; setTextColor(GOLD); letterSpacing = 0.08f; maxLines = 1 })
                addView(words, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = k.dp(1) })
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val send = FrameLayout(c).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(GOLD) }
                addView(k.icon(R.drawable.ic_wm_send, GOLD_INK, 16), FrameLayout.LayoutParams(k.dp(16), k.dp(16), Gravity.CENTER))
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            addView(send, LinearLayout.LayoutParams(k.dp(32), k.dp(32)).apply { leftMargin = k.dp(10) })
            contentDescription = (if (label != null) "Use $label version: " else "Use reply: ") + text
            setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); onUse() }
        }

        fun deal(views: List<View>, animate: Boolean) {
            cards.removeAllViews()
            cardScroll.scrollTo(0, 0)
            views.forEachIndexed { i, v ->
                // as tall as the words, and short ones share out the space that's left
                cards.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) topMargin = k.dp(6) })
                if (animate && k.motion) {
                    v.alpha = 0f; v.translationY = k.dp(10).toFloat()
                    v.animate().alpha(1f).translationY(0f).setStartDelay(45L * i).setDuration(240).setInterpolator(DecelerateInterpolator(2.2f)).start()
                }
            }
        }

        /** Three quiet placeholder cards while the replies are written (they breathe, unless animations are off). */
        fun loading() {
            val holders = (0 until 3).map { i ->
                LinearLayout(c).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL
                    background = k.shape(CARD_LOW, 16f)
                    setPadding(k.dp(14), 0, k.dp(54), 0)
                    minimumHeight = k.dp(56)
                    addView(View(c).apply { background = k.shape(0x1FFFFFFF, 4f) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, k.dp(9)))
                    addView(View(c).apply { background = k.shape(0x14FFFFFF, 4f) }, LinearLayout.LayoutParams(k.dp(listOf(150, 110, 170)[i]), k.dp(9)).apply { topMargin = k.dp(8) })
                    if (k.motion) ObjectAnimator.ofFloat(this, "alpha", 1f, 0.55f).apply {
                        duration = 700; startDelay = 120L * i; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE; start()
                    }
                }
            }
            deal(holders, animate = false)
        }

        /** One card with a message (nothing to reply to, can't read the chat, no internet) and maybe an action. */
        fun message(text: String, action: String? = null, onAction0: (() -> Unit)? = null, action2: String? = null, onAction2Raw: (() -> Unit)? = null) {
            // message(text, "Try again") { ... }: Kotlin hands a trailing block to the LAST parameter, so a one-button
            // message arrives with its click in onAction2Raw; it belongs to the first button
            val oneButton = onAction0 == null && action2 == null
            val onAction = if (oneButton) onAction2Raw else onAction0
            val onAction2 = if (oneButton) null else onAction2Raw
            val box = LinearLayout(c).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
                background = k.shape(CARD_LOW, 16f, 1, HAIR)
                setPadding(k.dp(20), k.dp(12), k.dp(20), k.dp(12))
                addView(TextView(c).apply { this.text = text; textSize = 14.5f; setTextColor(TEXT); gravity = Gravity.CENTER; setLineSpacing(0f, 1.12f) })
                if (action != null && onAction != null) addView(TextView(c).apply {
                    this.text = action; textSize = 14f; typeface = k.semibold; setTextColor(GOLD_INK); gravity = Gravity.CENTER
                    background = k.touchable(GOLD, 18f); setPadding(k.dp(18), 0, k.dp(18), 0)
                    setOnClickListener { onAction() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, k.dp(36)).apply { topMargin = k.dp(12) })
                if (action2 != null && onAction2 != null) addView(TextView(c).apply {
                    this.text = action2; textSize = 14f; typeface = k.semibold; setTextColor(GOLD); gravity = Gravity.CENTER
                    setPadding(k.dp(18), 0, k.dp(18), 0)
                    setOnClickListener { onAction2() }
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, k.dp(36)).apply { topMargin = k.dp(4) })
            }
            deal(listOf(box), animate = true)
        }

        fun show(b: Bundle, fresh: Boolean) {
            b.getString("error")?.let { err ->
                setMood(null)
                if (b.getString("need") == "signin") {
                    val welcome = b.getInt("welcome", 0)
                    message(if (welcome > 0) "Sign in to get $welcome free replies." else "You've used your free replies. Sign in to recharge and keep going.",
                        "Sign in with Google") { WingmanUpdate.signIn(c); close() }
                } else if (b.getString("need") == "limit") {
                    // out of replies: Recharge, and (when the server has it) inviting friends for free ones
                    fun open(screen: String) { WingmanBridge.ask(c, WingmanBridge.OPEN, Bundle().apply { putString("screen", screen) }) {} }
                    // Recharge opens the packs and Play's payment sheet right over the chat
                    if (b.getBoolean("rewards")) message(err, "Recharge", { open("buy"); close() }, "Earn 10 free: invite friends", { open("rewards") })
                    else message(err, "Recharge") { open("buy"); close() }
                } else if (b.getString("need") == "unused") {
                    // no "Try again": it can't work before tomorrow, and there is no set on screen to pick from
                    val later = "That's a lot of replies today without using one. New ones start at 5:30 am India time."
                    if (b.getBoolean("signedIn")) message(later)
                    else message("$later Or sign in to keep going.", "Sign in with Google") { WingmanUpdate.signIn(c); close() }
                } else message(err, "Try again") { load(true) }
                return
            }
            val replies = b.getStringArray("replies")?.toList().orEmpty()
            if (replies.isEmpty()) { setMood(null); message("Nothing to reply to yet. Type what you want to say, then tap Wingman."); return }
            wroteFromNote = tone == POLISH && b.getString("polishMode") == "write"
            setMood(b.getString("mood")?.takeIf { it.isNotBlank() })
            val labels = b.getStringArray("labels")?.toList()
            deal(replies.take(3).mapIndexed { i, r -> replyCard(r, labels?.getOrNull(i)?.takeIf { it.isNotBlank() }) { insert(ime, info, r, b, draft) } }, animate = fresh)
            if (b.getString("source") == "their") askWhoWrote()
        }

        load = { fresh ->
            val id = ++request
            val wait = toneWait
            toneWait = 0L
            val cached = cache[tone]?.takeIf { !fresh }
            if (cached != null) show(cached, fresh = false) else {
                setMood(null, loading = true)
                // switching tone keeps the old cards, dimmed, until the new ones come
                if (cards.childCount == 3 && cards.getChildAt(0) is LinearLayout && (cards.getChildAt(0) as LinearLayout).childCount == 2 && !fresh)
                    for (i in 0 until cards.childCount) cards.getChildAt(i).animate().alpha(0.4f).setDuration(150).start()
                else loading()
                main.postDelayed(later@{
                    // another tone, or closed, while waiting: nothing is asked, so no set is written that nobody will see
                    if (id != request) return@later
                    val data = Bundle().apply {
                        putBoolean("fresh", fresh)
                        putString("pkg", info?.packageName)
                        val now = panel?.takeIf { it.isLaidOut }?.let { p -> IntArray(2).also { p.getLocationOnScreen(it) }[1] }
                        putInt("keyboardTop", minOf(keyboardTop, now ?: keyboardTop))
                        putString("tone", if (tone == MY_WAY || tone == POLISH) "Mix" else tone)
                        if (tone == POLISH) putString("polish", draft)
                        putString("instruction", if (tone == MY_WAY) draft else "")
                    }
                    WingmanBridge.ask(c, WingmanBridge.REPLIES, data) { b ->
                        if (id != request) return@ask
                        when {
                            b == null -> { setMood(null); message("Open the Wingman app once, then try again.") }
                            b.getString("error") in setOf("no_assistant", "unreadable") && !clip.isNullOrBlank() && clip.length < 2000 -> {
                                // couldn't see the chat: reply to what they copied
                                WingmanBridge.ask(c, WingmanBridge.REPLIES, Bundle(data).apply { putString("their", clip); putBoolean("mine", clipMine) }) { b2 ->
                                    if (id != request) return@ask
                                    if (b2 == null) { setMood(null); message("Wingman didn't answer.", "Try again") { load(true) } }
                                    else {
                                        if (b2.getString("error") == null) cache[tone] = b2
                                        show(b2, fresh = true)
                                        // replied to a copied message because Wingman can't read the chat: offer the fix, now and
                                        // then (where the copying is felt), not on every reply
                                        val now = System.currentTimeMillis()
                                        if (b.getString("error") == "no_assistant" && b2.getString("error") == null && now - tipShownAt > 6 * 3600_000L) {
                                            tipShownAt = now
                                            cards.addView(TextView(c).apply {
                                                text = "Tired of copying? Let Wingman read the chat  ›"; textSize = 13.5f; typeface = k.semibold
                                                setTextColor(GOLD); gravity = Gravity.CENTER; setPadding(k.dp(12), k.dp(10), k.dp(12), k.dp(6))
                                                setOnClickListener { WingmanBridge.ask(c, WingmanBridge.SETUP, Bundle()) {}; close() }
                                            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                                        }
                                    }
                                }
                            }
                            b.getString("error") == "no_assistant" -> { setMood(null)
                                message(if (b.getBoolean("lost")) "The restart turned off chat reading. Turn it on, or copy their message."
                                    else "Let Wingman read the chat, or copy their message and tap the icon again.",
                                    if (b.getBoolean("lost")) "Turn it on" else "Set up") {
                                    WingmanBridge.ask(c, WingmanBridge.SETUP, Bundle()) {}
                                } }
                            b.getString("error") == "unreadable" -> { setMood(null); message("Couldn't read this chat. Copy their message, then tap the Wingman icon.") }
                            else -> { if (b.getString("error") == null) cache[tone] = b; show(b, fresh = true) }
                        }
                    }
                }, wait)
            }
        }

        paintTones()
        sw.stripContainer?.visibility = View.GONE
        keys.visibility = View.INVISIBLE        // keeps the key area's size; the strip's height joins the panel
        wrapper.addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, totalH))
        panel = root
        if (Build.VERSION.SDK_INT >= 33) ime.window?.window?.let { w ->
            val cb = android.window.OnBackInvokedCallback { close() }
            w.onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb)
            backCallback = cb; backWindow = w
        }
        if (k.motion) { root.alpha = 0f; root.animate().alpha(1f).setDuration(140).start() }
        load(false)
    }

    /** The reply replaces what's in the box; one reply is charged; back to the keys, with Undo for 5 seconds. */
    private fun insert(ime: LatinIME, info: EditorInfo?, reply: String, b: Bundle, before: String) {
        val ic = ime.currentInputConnection ?: return
        ic.beginBatchEdit()
        ic.finishComposingText()
        ic.performContextMenuAction(android.R.id.selectAll)
        ic.commitText(reply, 1)
        ic.endBatchEdit()
        WingmanBridge.ask(ime, WingmanBridge.USED, Bundle().apply {
            putString("genId", b.getString("genId")); putString("text", reply)
            putString("pkg", info?.packageName); putString("contact", b.getString("contact"))
        }) {}
        close()
        if (before.isNotEmpty()) showUndo(ime, before)
    }

    private fun showUndo(ime: LatinIME, before: String) {
        // in the suggestion strip, over the word suggestions: never over a key someone is about to type
        val sw = KeyboardSwitcher.getInstance()
        val host = (sw.stripContainer as? FrameLayout) ?: sw.wrapperView ?: return
        val k = Kit(ime)
        val chip = LinearLayout(ime).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = LayerDrawable(arrayOf(k.touchable(VELVET, 18f, 1, RIM)))
            setPadding(k.dp(12), 0, k.dp(14), 0); elevation = 6 * k.d
            addView(k.icon(R.drawable.ic_wm_undo, GOLD, 16), LinearLayout.LayoutParams(k.dp(16), k.dp(16)).apply { rightMargin = k.dp(6) })
            addView(TextView(ime).apply { text = "Undo"; textSize = 14f; typeface = k.semibold; setTextColor(TEXT) })
            contentDescription = "Undo: put back what you typed"
            setOnClickListener {
                ime.currentInputConnection?.let { ic ->
                    ic.beginBatchEdit(); ic.performContextMenuAction(android.R.id.selectAll); ic.commitText(before, 1); ic.endBatchEdit()
                }
                (parent as? ViewGroup)?.removeView(this)
            }
        }
        host.addView(chip, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, k.dp(32), Gravity.CENTER_VERTICAL or Gravity.START).apply { leftMargin = k.dp(8) })
        undoChip = chip
        main.postDelayed({ (chip.parent as? ViewGroup)?.removeView(chip) }, 5000)
    }
}
