package com.wingman.app.a11y

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.wingman.app.core.Languages
import com.wingman.app.core.Prefs
import com.wingman.app.core.Suggestion
import com.wingman.app.ui.Design
import com.wingman.app.ui.Icon
import com.wingman.app.ui.IconDrawable
import kotlin.math.abs
import kotlinx.coroutines.launch

/**
 * The floating bubble and the reply panel, drawn as accessibility overlays (no extra permission).
 *
 * Wingman in a dinner jacket: deep aubergine velvet with a rani pink ribbon along the top, the Wink in the corner, and
 * three replies dealt like cards, each with its own gold Send button. Always dark, with a light rim.
 * Shadows are plain, never tinted. Nothing here waits on the network to draw, and with animations off nothing moves.
 */
class OverlayController(private val svc: ReplyAccessibilityService) {

    private val wm = svc.getSystemService(WindowManager::class.java)
    private val ctx: Context = svc

    // Colours: the brand on a fixed dark card (aubergine velvet, rani pink for what's chosen, marigold for Send).
    private val velvetTop = Color.parseColor("#34103F")
    private val velvet = Color.parseColor("#200826")         // the panel
    private val card = Color.parseColor("#45184F")           // a reply
    private val cardLow = Color.parseColor("#37123F")
    private val chip = Color.parseColor("#2F0E38")
    private val rim = Color.parseColor("#3DFFFFFF")          // the edge that separates it from the chat behind
    private val hair = Color.parseColor("#24FFFFFF")
    private val accent = Color.parseColor("#DB0A70")         // what's chosen
    private val onAccent = Color.WHITE
    private val accentHot = Color.parseColor("#FF4F9A")
    private val gold = Color.parseColor("#FFB400")           // Send, the mood line, the reply's tag
    private val goldInk = Color.parseColor("#26092F")
    private val textMain = Color.parseColor("#FFF3F8")
    private val textDim = Color.parseColor("#D9BBD3")
    private val warn = Color.parseColor("#FF9DB0")
    private val radius = 26
    private val chipRadius = 50

    private var bubble: View? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: View? = null

    private lateinit var status: TextView
    private lateinit var statusIcon: ImageView
    private lateinit var hint: TextView
    private lateinit var list: LinearLayout
    private lateinit var instructionBox: EditText
    private lateinit var langBtn: TextView
    private val toneChips = mutableListOf<TextView>()
    private val sheens = mutableListOf<Sheen>()

    var selectedTone: String = Prefs.defaultTone; private set
    var selectedLanguage: String = Prefs.language; private set

    val panelOpen: Boolean get() = panel != null

    private fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()
    private fun dpf(v: Float) = v * ctx.resources.displayMetrics.density

    /** Motion only when Android's animations are on. */
    private val moves get() = ValueAnimator.areAnimatorsEnabled()

    private fun rounded(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    /** [content] with a soft touch ripple clipped to the same rounded shape. */
    private fun pressable(content: Drawable, radiusDp: Int, ink: Int = Color.WHITE): Drawable =
        RippleDrawable(ColorStateList.valueOf((ink and 0x00FFFFFF) or 0x33000000), content, rounded(Color.WHITE, radiusDp))

    private fun icon(i: Icon, color: Int, sizeDp: Int) = ImageView(ctx).apply {
        setImageDrawable(IconDrawable(ctx, i, color, sizeDp))
        scaleType = ImageView.ScaleType.CENTER
    }

    // ------------------------------------------------------------------ bubble

    private var bubbleMenu: View? = null
    private var target: View? = null                 // the ✕ at the bottom, while the bubble is dragged
    private var targetParams: WindowManager.LayoutParams? = null
    private var undoChip: View? = null               // "Bubble hidden for 1 hour · Undo"
    private val handler = Handler(Looper.getMainLooper())
    private val removeChip = Runnable { hideChip() }
    private val bubbleSize get() = dp(52)

    fun setBubbleVisible(show: Boolean) {
        if (show && bubble == null) addBubble()
        val b = bubble ?: return
        if (show && b.visibility != View.VISIBLE) bubbleParams?.let { placeBubble(it); runCatching { wm.updateViewLayout(b, it) } }
        if (!show) { closeBubbleMenu(); hideTarget() }
        b.visibility = if (show) View.VISIBLE else View.GONE
    }

    /** The whole screen, and the part of it clear of the status bar, the navigation bar and a camera cutout. */
    private fun screen(): Pair<android.graphics.Point, Rect> {
        if (Build.VERSION.SDK_INT >= 30) {
            val m = wm.currentWindowMetrics
            val b = m.bounds
            val i = m.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            return android.graphics.Point(b.width(), b.height()) to Rect(i.left, i.top, b.width() - i.right, b.height() - i.bottom)
        }
        val dm = ctx.resources.displayMetrics
        @SuppressLint("InternalInsetResource", "DiscouragedApi")
        val id = ctx.resources.getIdentifier("status_bar_height", "dimen", "android")
        val top = if (id > 0) ctx.resources.getDimensionPixelSize(id) else dp(24)
        return android.graphics.Point(dm.widthPixels, dm.heightPixels) to Rect(0, top, dm.widthPixels, dm.heightPixels)
    }

    /** Puts the bubble where it rests: on its edge, at its height, inside the safe area. */
    private fun placeBubble(p: WindowManager.LayoutParams) {
        val (size, safe) = screen()
        val s = bubbleSize
        p.x = if (Prefs.bubbleRight) safe.right - s - dp(4) else safe.left + dp(4)
        p.y = (Prefs.bubbleYFraction * size.y).toInt().coerceIn(safe.top + dp(4), maxOf(safe.top + dp(4), safe.bottom - s - dp(4)))
    }

    /** Rotation, a folding phone opening, a new display size: the bubble goes back to its edge and height. */
    fun onScreenChanged() {
        closeBubbleMenu(); hideTarget(); hideChip()
        val b = bubble ?: return
        val p = bubbleParams ?: return
        placeBubble(p)
        runCatching { wm.updateViewLayout(b, p) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val size = bubbleSize
        // the Wink (Wingman's mark) on a pink circle, the same as the app icon
        val v = ImageView(ctx).apply {
            setImageResource(com.wingman.app.R.drawable.ic_mark)
            setPadding(dp(5), dp(5), dp(5), dp(5))          // a pink rim, so the face sits inside the circle
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(accent) }
            scaleType = ImageView.ScaleType.FIT_CENTER
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
            clipToOutline = true
            elevation = dp(6).toFloat()
            alpha = 0.96f
            contentDescription = "Wingman: suggest a reply"
            setOnClickListener { svc.onBubbleTapped() }     // a tap, or a double-tap with TalkBack
        }
        // The long-press menu's choices, also as actions for TalkBack and Switch Access
        ViewCompat.addAccessibilityAction(v, "Hide for 1 hour") { _, _ -> svc.hideBubble("menu_hour"); true }
        ViewCompat.addAccessibilityAction(v, "Hide in this app") { _, _ -> svc.hideBubble("menu_app"); true }
        ViewCompat.addAccessibilityAction(v, "Hide until I turn it back on") { _, _ -> svc.hideBubble("menu_off"); true }
        val (screenSize, _) = screen()
        Prefs.migrateBubblePosition(screenSize.x, screenSize.y, size)
        val p = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        placeBubble(p)
        val slop = ViewConfiguration.get(ctx).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var dragging = false; var held = false; var overTarget = false
        val longPress = Runnable {
            if (!dragging) { held = true; v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); openBubbleMenu() }
        }
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y
                    dragging = false; held = false; overTarget = false
                    closeBubbleMenu()
                    handler.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && !held && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        handler.removeCallbacks(longPress)
                        showTarget()
                    }
                    if (dragging) {
                        val (sz, _) = screen()
                        p.x = (startX + dx).toInt().coerceIn(0, sz.x - size)
                        p.y = (startY + dy).toInt().coerceIn(0, sz.y - size)
                        runCatching { wm.updateViewLayout(view, p) }
                        val over = isOverTarget(p)
                        if (over != overTarget) {
                            overTarget = over
                            highlightTarget(over)
                            if (over) view.performHapticFeedback(
                                if (Build.VERSION.SDK_INT >= 27) HapticFeedbackConstants.TEXT_HANDLE_MOVE else HapticFeedbackConstants.CLOCK_TICK
                            )
                        }
                    }
                    true
                }
                // A cancelled gesture (the system took it) is finished like a lift: snapped to an edge and saved.
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPress)
                    if (dragging) {
                        dragging = false
                        hideTarget()
                        if (overTarget) {
                            // Dropped on ✕ (or cancelled over it): it keeps its old place for when it comes back.
                            p.x = startX; p.y = startY
                            runCatching { wm.updateViewLayout(view, p) }
                            if (e.actionMasked == MotionEvent.ACTION_UP) {
                                view.performHapticFeedback(
                                    if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
                                )
                                svc.hideBubble("drag")
                                showHiddenChip()
                            }
                        } else {
                            val (sz, _) = screen()
                            Prefs.bubbleRight = p.x + size / 2 >= sz.x / 2
                            Prefs.bubbleYFraction = p.y.toFloat() / sz.y.coerceAtLeast(1)
                            placeBubble(p)                       // snap to the nearest edge, inside the safe area
                            runCatching { wm.updateViewLayout(view, p) }
                        }
                        overTarget = false
                    } else if (!held && e.actionMasked == MotionEvent.ACTION_UP) {
                        view.performClick()
                    }
                    true
                }
                else -> false
            }
        }
        wm.addView(v, p)
        bubble = v; bubbleParams = p
    }

    /** The ✕ at the bottom centre while the bubble is dragged: drop the bubble on it to hide it for an hour. It never
     *  takes a touch (the drag stays with the bubble). */
    private fun showTarget() {
        if (target != null) return
        val s = dp(60)
        val (size, safe) = screen()
        val v = ImageView(ctx).apply {
            setImageDrawable(IconDrawable(ctx, Icon.CLOSE, textMain, 26))
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(velvet); setStroke(dp(1), rim) }
            elevation = dp(8).toFloat()
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val p = WindowManager.LayoutParams(
            s, s,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = size.x / 2 - s / 2
            y = safe.bottom - s - dp(36)
        }
        runCatching { wm.addView(v, p) }.onFailure { return }
        target = v; targetParams = p
        if (moves) { v.alpha = 0f; v.scaleX = 0.6f; v.scaleY = 0.6f; v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start() }
    }

    private fun isOverTarget(b: WindowManager.LayoutParams): Boolean {
        val t = targetParams ?: return false
        val tx = t.x + t.width / 2f; val ty = t.y + t.height / 2f
        val bx = b.x + bubbleSize / 2f; val by = b.y + bubbleSize / 2f
        return Math.hypot((bx - tx).toDouble(), (by - ty).toDouble()) < dp(64)
    }

    private fun highlightTarget(on: Boolean) {
        val v = target ?: return
        (v.background as? GradientDrawable)?.setColor(if (on) accent else velvet)
        if (moves) v.animate().scaleX(if (on) 1.2f else 1f).scaleY(if (on) 1.2f else 1f).setDuration(120).start()
        else { v.scaleX = if (on) 1.2f else 1f; v.scaleY = v.scaleX }
    }

    private fun hideTarget() {
        target?.let { runCatching { wm.removeView(it) } }
        target = null; targetParams = null
    }

    /** "Bubble hidden for 1 hour · Undo", at the bottom for 4 seconds. */
    private fun showHiddenChip() {
        hideChip()
        val (size, safe) = screen()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(velvet, 50, rim)
            elevation = dp(10).toFloat()
            setPadding(dp(18), 0, dp(6), 0)
            minimumHeight = dp(48)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        row.addView(TextView(ctx).apply { text = "Bubble hidden for 1 hour"; setTextColor(textMain); textSize = 14f })
        row.addView(TextView(ctx).apply {
            text = "Undo"; setTextColor(gold); textSize = 14f; typeface = Design.font(600); gravity = Gravity.CENTER
            minHeight = dp(44); setPadding(dp(14), 0, dp(14), 0)
            background = pressable(rounded(Color.TRANSPARENT, 50), 50, gold)
            setOnClickListener { hideChip(); svc.undoSnooze() }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
        val frame = FrameLayout(ctx).apply { setPadding(dp(12), dp(12), dp(12), dp(12)); clipToPadding = false; addView(row) }
        val p = WindowManager.LayoutParams(
            WRAP, WRAP,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (size.y - safe.bottom) + dp(28)
        }
        runCatching { wm.addView(frame, p) }.onFailure { return }
        undoChip = frame
        if (moves) { row.alpha = 0f; row.translationY = dpf(12f); row.animate().alpha(1f).translationY(0f).setDuration(200).start() }
        handler.postDelayed(removeChip, 4_000)
    }

    private var backChip: View? = null
    private val removeBackChip = Runnable { hideBackChip() }

    /** "Bubble is on · Back to Wingman", at the bottom for 8 seconds, after the switch went on from Wingman's setup
     *  (ReplyAccessibilityService.comeBack). Covers phones that stop Wingman opening itself; gone once Wingman is in front. */
    fun showBackChip(onTap: () -> Unit) {
        hideBackChip()
        val (size, safe) = screen()
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = rounded(velvet, 50, rim)
            elevation = dp(10).toFloat()
            setPadding(dp(18), 0, dp(6), 0)
            minimumHeight = dp(48)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        row.addView(TextView(ctx).apply { text = "Bubble is on ✓"; setTextColor(textMain); textSize = 14f })
        row.addView(TextView(ctx).apply {
            text = "Back to Wingman"; setTextColor(gold); textSize = 14f; typeface = Design.font(600); gravity = Gravity.CENTER
            minHeight = dp(44); setPadding(dp(14), 0, dp(14), 0)
            background = pressable(rounded(Color.TRANSPARENT, 50), 50, gold)
            setOnClickListener { hideBackChip(); onTap() }
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(6) })
        val frame = FrameLayout(ctx).apply { setPadding(dp(12), dp(12), dp(12), dp(12)); clipToPadding = false; addView(row) }
        val p = WindowManager.LayoutParams(
            WRAP, WRAP,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = (size.y - safe.bottom) + dp(28)
        }
        runCatching { wm.addView(frame, p) }.onFailure { return }
        backChip = frame
        handler.postDelayed(removeBackChip, 8_000)
    }

    fun hideBackChip() {
        handler.removeCallbacks(removeBackChip)
        backChip?.let { runCatching { wm.removeView(it) } }
        backChip = null
    }

    private fun hideChip() {
        handler.removeCallbacks(removeChip)
        undoChip?.let { runCatching { wm.removeView(it) } }
        undoChip = null
    }

    /** Long-press on the bubble: three ways to put it away. Next to the bubble, on the side away from its edge. */
    @SuppressLint("ClickableViewAccessibility")
    private fun openBubbleMenu() {
        closeBubbleMenu()
        val bp = bubbleParams ?: return
        val (size, safe) = screen()
        val w = dp(268)
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(velvet, 22, rim)
            elevation = dp(12).toFloat()
            setPadding(0, dp(8), 0, dp(8))
        }
        card.addView(TextView(ctx).apply {
            text = "Hide the bubble"; setTextColor(textDim); textSize = 12f; typeface = Design.font(600)
            setPadding(dp(18), dp(4), dp(18), dp(6))
        })
        fun item(label: String, how: String) = card.addView(TextView(ctx).apply {
            text = label; setTextColor(textMain); textSize = 15f; gravity = Gravity.CENTER_VERTICAL
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            minHeight = dp(48); setPadding(dp(18), 0, dp(18), 0)
            background = pressable(rounded(Color.TRANSPARENT, 0), 0)
            setOnClickListener { closeBubbleMenu(); svc.hideBubble(how) }
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        item("For 1 hour", "menu_hour")
        item("In ${svc.currentAppLabel()}", "menu_app")
        item("Until I turn it back on", "menu_off")
        val p = WindowManager.LayoutParams(
            w, WRAP,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (Prefs.bubbleRight) (bp.x - w - dp(8)).coerceAtLeast(safe.left) else (bp.x + bubbleSize + dp(8)).coerceAtMost(size.x - w)
            y = bp.y.coerceIn(safe.top, maxOf(safe.top, safe.bottom - dp(170)))
        }
        // A tap anywhere else closes it.
        card.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_OUTSIDE) { closeBubbleMenu(); true } else false }
        runCatching { wm.addView(card, p) }.onFailure { return }
        bubbleMenu = card
        if (moves) { card.alpha = 0f; card.scaleX = 0.94f; card.scaleY = 0.94f; card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start() }
    }

    private fun closeBubbleMenu() {
        bubbleMenu?.let { runCatching { wm.removeView(it) } }
        bubbleMenu = null
    }

    // ------------------------------------------------------------------ panel

    /** [kind] is KnownApps.kindOf the app: a chat gets texting styles, an email, work app or any other screen gets
     *  writing styles and a plain header (its "title" is often a page or status line, not a person). */
    fun openPanel(contact: String?, appLabel: String, kind: String = "chat") {
        closePanel()
        bubble?.visibility = View.GONE
        selectedTone = startingTone(Prefs.defaultTone, kind, appLabel)
        selectedLanguage = Prefs.language

        // The window: a little room around the card for its shadow.
        val frame = object : FrameLayout(ctx) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    closePanel(); return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            clipChildren = false; clipToPadding = false
            setPadding(dp(10), dp(4), dp(10), dp(22))
        }
        val backdrop = PanelBackdrop()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = backdrop
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setRoundRect(0, 0, v.width, v.height, dpf(radius.toFloat()))
            }
            setPadding(dp(16), dp(20), dp(16), dp(8))
            elevation = dp(14).toFloat()
        }
        frame.addView(root, FrameLayout.LayoutParams(MATCH, WRAP))

        // Header: who it's for (the Wink and "Reply to …"), the language, close
        val header = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val who = if (contact.isNullOrBlank() || kind == "other") null else contact
        header.addView(ImageView(ctx).apply {
            setImageResource(com.wingman.app.R.drawable.ic_mark)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) = o.setOval(0, 0, v.width, v.height)
            }
        }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(10) })
        val titles = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(ctx).apply {
            text = if (who == null) "Your reply" else "Reply to $who"
            setTextColor(textMain)
            textSize = 17f; typeface = Design.font(600)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        })
        titles.addView(TextView(ctx).apply {
            text = appLabel; setTextColor(textDim); textSize = 12f
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            visibility = if (appLabel.isBlank()) View.GONE else View.VISIBLE
        }, LinearLayout.LayoutParams(WRAP, WRAP))
        header.addView(titles, LinearLayout.LayoutParams(0, WRAP, 1f))
        langBtn = pill(Languages.shortLabel(selectedLanguage), selected = false).apply {
            contentDescription = "Reply language"
            setOnClickListener { cycleLanguage() }
        }
        header.addView(langBtn)
        header.addView(icon(Icon.CLOSE, textDim, 20).apply {
            background = pressable(rounded(chip, 50, hair), chipRadius)
            contentDescription = "Close"
            setOnClickListener { closePanel() }
        }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { leftMargin = dp(8) })
        root.addView(header)

        // One line of status: the mood they're in, "Thinking…", or what went wrong
        val statusRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        statusIcon = icon(Icon.SPARK, gold, 14)
        statusRow.addView(statusIcon, LinearLayout.LayoutParams(dp(14), dp(14)).apply { rightMargin = dp(8) })
        status = TextView(ctx).apply {
            setTextColor(textDim); textSize = 14f; setLineSpacing(0f, 1.15f)
            text = "Pick a style and I'll write three."
        }
        statusRow.addView(status, LinearLayout.LayoutParams(0, WRAP, 1f))
        root.addView(statusRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })

        // Replies: the main thing, shown first
        list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        val baseMaxH = (ctx.resources.displayMetrics.heightPixels * 0.42).toInt()
        replyMaxH = baseMaxH
        // The replies scroll inside the space that is left: when the keyboard comes up for "Say it my way", this list
        // gets shorter (and scrolls) instead of the text box below it being squeezed.
        val scroll = object : ScrollView(ctx) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec(replyMaxH, View.MeasureSpec.AT_MOST))
            }
        }.apply { isVerticalScrollBarEnabled = true; isScrollbarFadingEnabled = true; clipChildren = false; overScrollMode = View.OVER_SCROLL_NEVER }
        replyScroll = scroll
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })

        hint = TextView(ctx).apply {
            setTextColor(textDim); textSize = 12f; visibility = View.GONE
        }
        root.addView(hint, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12); leftMargin = dp(2) })

        // Style chips: one tap = new replies in that style
        val chipRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        toneChips.clear()
        (if (kind == "chat") quickTones(appLabel) else WRITING_TONES).forEach { (label, tone) ->
            val c = pill(label, selected = tone == selectedTone)
            c.tag = tone
            c.setOnClickListener {
                selectedTone = tone
                toneChips.forEach { t -> stylePill(t, t.tag == tone) }
                svc.generate(selectedTone, instructionBox.text.toString(), forceScreenshot = false, via = "tone")
            }
            toneChips += c
            chipRow.addView(c, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        val writeChip = pill("Say it my way", selected = false).apply {
            setCompoundDrawablesRelative(IconDrawable(ctx, Icon.PEN, gold, 16).apply { setBounds(0, 0, dp(16), dp(16)) }, null, null, null)
            compoundDrawablePadding = dp(6)
            setTextColor(gold)
        }
        chipRow.addView(writeChip)
        root.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            setPadding(0, 0, dp(16), 0)
            addView(chipRow)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12); rightMargin = -dp(16) })

        // "Say it my way" box, hidden until asked for
        val instrRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM; isBaselineAligned = false; visibility = View.GONE }
        instructionBox = EditText(ctx).apply {
            hint = "What do you want to say?"
            setHintTextColor((textDim and 0x00FFFFFF) or 0xB3000000.toInt()); setTextColor(textMain); textSize = 15f
            background = rounded(chip, 16, accentHot)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            // Enter starts a new line (people write 2 or 3 short messages, one per line); the Go button sends it
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION
            maxLines = 4
        }
        instrRow.addView(instructionBox, LinearLayout.LayoutParams(0, WRAP, 1f))
        instrRow.addView(TextView(ctx).apply {
            text = "Go"; textSize = 15f; typeface = Design.font(600); setTextColor(goldInk); gravity = Gravity.CENTER
            background = pressable(rounded(gold, chipRadius), chipRadius, goldInk)
            setOnClickListener { runFromBox() }
        }, LinearLayout.LayoutParams(dp(56), dp(44)).apply { leftMargin = dp(8); bottomMargin = dp(1) })   // Go sits by the last line
        root.addView(instrRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        writeChip.setOnClickListener {
            instrRow.visibility = if (instrRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            if (instrRow.visibility == View.VISIBLE) focusInstruction() else setPanelFocusable(false)
        }
        // The panel only takes the keyboard while you type an instruction (see setPanelFocusable)
        instructionBox.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP && panelParams?.flags?.and(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) != 0) focusInstruction()
            false
        }

        // Small footer, under a hairline
        root.addView(View(ctx).apply { setBackgroundColor(hair) }, LinearLayout.LayoutParams(MATCH, dp(1)).apply { topMargin = dp(12) })
        val footer = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        footer.addView(link(Icon.REFRESH, "New replies") { svc.generate(selectedTone, instructionBox.text.toString(), forceScreenshot = false, via = "new") })
        footer.addView(link(Icon.CAMERA, "Read screen again") { svc.generate(selectedTone, instructionBox.text.toString(), forceScreenshot = true, via = "screen") })
        footer.addView(View(ctx), LinearLayout.LayoutParams(0, 1, 1f))
        footer.addView(link(Icon.FLAG, "Report") { toggleReport() })
        root.addView(footer, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(2); leftMargin = -dp(6); rightMargin = -dp(6) })

        // Report bad AI replies without leaving the app (Google Play AI-content policy)
        reportRow = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        reportRow.addView(TextView(ctx).apply {
            text = "What's wrong with these replies?"; setTextColor(textMain); textSize = 14f; typeface = Design.font(600)
        })
        val reasons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Offensive", "Sexual", "Hateful", "Harmful", "Other").forEach { r ->
            reasons.addView(pill(r, selected = false).apply {
                setOnClickListener { submitReport(r) }
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { rightMargin = dp(8) })
        }
        reportRow.addView(HorizontalScrollView(ctx).apply { isHorizontalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER; addView(reasons) },
            LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })
        root.addView(reportRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6); bottomMargin = dp(6) })

        val p = WindowManager.LayoutParams(
            MATCH, WRAP,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Not focusable at first, so the chat app keeps its message box focused and its keyboard open (typing the reply
            // in afterwards needs that box). It becomes focusable only while you type an instruction. Touches outside still
            // reach the chat app.
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            // top of the screen so the keyboard never covers it
            gravity = Gravity.TOP
            y = dp(26)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
        }
        wm.addView(frame, p)
        panel = frame
        panelParams = p
        frame.viewTreeObserver.addOnGlobalLayoutListener { fitAboveKeyboard(frame, root, baseMaxH) }
        // The keyboard's height, when the panel has it (while typing in "Say it my way")
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(frame) { _, insets ->
            imeHeight = insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.ime()).bottom
            frame.post { fitAboveKeyboard(frame, root, baseMaxH) }
            insets
        }

        // It arrives: down a touch, easing out.
        if (moves) {
            root.alpha = 0f; root.translationY = -dpf(12f); root.scaleX = 0.98f; root.scaleY = 0.98f
            root.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(DecelerateInterpolator(2.2f)).start()
        }
    }

    private var panelParams: WindowManager.LayoutParams? = null
    private var replyMaxH = 0
    private var imeHeight = 0
    private var replyScroll: ScrollView? = null
    private val visible = android.graphics.Rect()
    private val panelAt = IntArray(2)

    /** Gives the reply list only the height that's left between the panel's top and the keyboard (or the screen's bottom),
     *  so everything under it, the "Say it my way" box first, keeps its full size. */
    private fun fitAboveKeyboard(frame: View, root: View, baseMaxH: Int) {
        val sc = replyScroll ?: return
        frame.getWindowVisibleDisplayFrame(visible)
        root.getLocationOnScreen(panelAt)
        val screenH = if (Build.VERSION.SDK_INT >= 30) wm.currentWindowMetrics.bounds.height() else ctx.resources.displayMetrics.heightPixels
        val bottom = minOf(visible.bottom, if (imeHeight > 0) screenH - imeHeight else screenH)
        // everything in the panel but the replies, at its natural height (the window itself may be cut by the keyboard)
        var others = root.paddingTop + root.paddingBottom
        val rg = root as? ViewGroup ?: return
        val w = View.MeasureSpec.makeMeasureSpec((root.width - root.paddingLeft - root.paddingRight).coerceAtLeast(1), View.MeasureSpec.EXACTLY)
        for (i in 0 until rg.childCount) {
            val c = rg.getChildAt(i)
            if (c === sc || c.visibility == View.GONE) continue
            c.measure(w, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
            val lp = c.layoutParams as? ViewGroup.MarginLayoutParams
            others += c.measuredHeight + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
        }
        val room = bottom - panelAt[1] - others - dp(12)
        val want = room.coerceIn(dp(110), baseMaxH)
        if (want != replyMaxH) { replyMaxH = want; sc.requestLayout() }
    }

    /** Lets the panel take the keyboard (for the instruction box) or gives it back to the chat app. */
    private fun setPanelFocusable(focusable: Boolean) {
        val v = panel ?: return
        val p = panelParams ?: return
        val f = if (focusable) p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                else p.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        if (f == p.flags) return
        if (!focusable) ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(v.windowToken, 0)
        p.flags = f
        // The panel stays where it is (no pan or resize by Android); fitAboveKeyboard shortens the reply list instead.
        p.softInputMode = (if (focusable) WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE else WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun focusInstruction() {
        setPanelFocusable(true)
        instructionBox.post {
            instructionBox.requestFocus()
            ctx.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                ?.showSoftInput(instructionBox, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private lateinit var reportRow: LinearLayout

    private fun toggleReport() {
        if (lastItems.isEmpty()) { svc.toast("No replies to report yet"); return }
        reportRow.visibility = if (reportRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE
    }

    private fun submitReport(reason: String) {
        val items = lastItems.map { it.text }
        val mood = lastMood
        reportRow.visibility = View.GONE
        clearList()
        hint.visibility = View.GONE
        setStatus(Icon.CHECK, textDim, "Thanks, reported. These replies are hidden.")
        lastItems = emptyList()
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Main).launch {
            com.wingman.app.core.Reports.send(reason, items, mood)
        }
    }

    private fun runFromBox() {
        setPanelFocusable(false)          // the keyboard goes back to the chat app
        svc.generate(selectedTone, instructionBox.text.toString(), forceScreenshot = false, via = "instruction")
    }

    private fun cycleLanguage() {
        val codes = Languages.ALL.map { it.first }
        selectedLanguage = codes[(codes.indexOf(selectedLanguage) + 1) % codes.size]
        langBtn.text = Languages.shortLabel(selectedLanguage)
        svc.generate(selectedTone, instructionBox.text.toString(), forceScreenshot = false, via = "language")
    }

    fun closePanel() {
        closeBubbleMenu()
        setPanelFocusable(false)
        stopSheens()
        panel?.let { runCatching { wm.removeView(it) } }
        panelParams = null
        val wasOpen = panel != null
        panel = null
        if (wasOpen) svc.onPanelClosed()
    }

    fun setHiddenForCapture(hidden: Boolean) {
        val vis = if (hidden) View.INVISIBLE else View.VISIBLE
        panel?.visibility = vis
        if (hidden) bubble?.visibility = View.GONE
    }

    fun removeAll() {
        closeBubbleMenu(); hideTarget(); hideChip()
        stopSheens()
        panel?.let { runCatching { wm.removeView(it) } }
        bubble?.let { runCatching { wm.removeView(it) } }
        panel = null; bubble = null
    }

    // ------------------------------------------------------------------ states

    private fun setStatus(i: Icon, color: Int, msg: String) {
        statusIcon.setImageDrawable(IconDrawable(ctx, i, color, 14))
        status.setTextColor(color)
        status.text = msg
    }

    private fun clearList() {
        stopSheens()
        list.removeAllViews()
    }

    private fun stopSheens() {
        sheens.forEach { it.stop() }
        sheens.clear()
    }

    /** "Thinking…": three cards being written, with a slow sheen passing over them. */
    fun showLoading(msg: String) {
        if (panel == null) return
        setStatus(Icon.SPARK, gold, msg)
        hint.visibility = View.GONE
        clearList()
        repeat(3) { n ->
            val sheen = Sheen(n)
            sheens += sheen
            list.addView(View(ctx).apply { background = sheen }, LinearLayout.LayoutParams(MATCH, dp(if (n == 1) 74 else 56)).apply { topMargin = dp(8) })
        }
    }

    fun showError(msg: String) {
        if (panel == null) return
        clearList()
        hint.visibility = View.GONE
        setStatus(Icon.WARN, warn, msg)
    }

    /** Today's replies are used up (the server's "limit"): the day's top-up in one tap, and the monthly plans under it. */
    fun showLimit() {
        if (panel == null) return
        clearList()
        hint.visibility = View.GONE
        setStatus(Icon.WARN, warn, "You're out of replies")
        list.addView(TextView(ctx).apply {
            text = "Recharge to keep going." + (if (Prefs.freeDaily > 0) " Your ${Prefs.freeDaily} free replies come back at 5:30 am India time." else "")
            textSize = 14f; setTextColor(textDim); setLineSpacing(0f, 1.15f)
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
        list.addView(TextView(ctx).apply {
            text = "Recharge ${com.wingman.app.core.Billing.replies(com.wingman.app.ui.TopUpActivity.PACK)} replies · ${com.wingman.app.core.Billing.price(com.wingman.app.ui.TopUpActivity.PACK) ?: "₹" + com.wingman.app.core.Billing.RUPEES[com.wingman.app.ui.TopUpActivity.PACK]}"
            textSize = 15f; typeface = Design.font(600); setTextColor(goldInk); gravity = Gravity.CENTER
            minHeight = dp(48)
            background = pressable(rounded(gold, 50), 50, goldInk)
            setOnClickListener { svc.openTopUp() }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        list.addView(TextView(ctx).apply {
            text = "Other packs"; textSize = 14f; setTextColor(textMain); gravity = Gravity.CENTER
            minHeight = dp(44)
            setOnClickListener {
                closePanel()
                runCatching {
                    ctx.startActivity(android.content.Intent(ctx, com.wingman.app.ui.PlansActivity::class.java)
                        .putExtra(com.wingman.app.ui.PlansActivity.EXTRA_SOURCE, "bubble_limit")
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4) })
    }

    /** The server answered 426: this build is too old. One line and a button into Wingman, where the update is. */
    fun showUpdateNeeded() {
        if (panel == null) return
        clearList()
        hint.visibility = View.GONE
        setStatus(Icon.WARN, warn, "Update Wingman to keep getting replies")
        list.addView(TextView(ctx).apply {
            text = "Update Wingman"; textSize = 15f; typeface = Design.font(600); setTextColor(goldInk); gravity = Gravity.CENTER
            minHeight = dp(48)
            background = pressable(rounded(gold, 50), 50, goldInk)
            setOnClickListener { svc.openApp() }
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
    }

    private var lastItems: List<Suggestion> = emptyList()
    private var lastMood: String = ""

    fun showSuggestions(items: List<Suggestion>, usedScreenshot: Boolean, mood: String = "") {
        lastItems = items; lastMood = mood
        if (panel == null) return
        if (mood.isNotBlank()) setStatus(Icon.SPARK, gold, mood.replaceFirstChar(Char::uppercase))
        else setStatus(Icon.SPARK, textDim, "Here are three.")
        val sends = "Gold sends it."
        hint.text = "Tap one to type it in. $sends Hold to copy." + if (usedScreenshot) " Read from a screenshot." else ""
        hint.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
        clearList()
        items.forEachIndexed { n, s ->
            val v = suggestionCard(s, n, last = n == items.size - 1)
            list.addView(v)
            // Dealt one after the other, each settling into place.
            if (moves) {
                v.alpha = 0f; v.translationY = dpf(12f); v.scaleX = 0.98f; v.scaleY = 0.98f
                v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f).setStartDelay(60L + n * 85L).setDuration(300)
                    .setInterpolator(DecelerateInterpolator(2.2f)).start()
            }
        }
    }

    /** One reply: its flavour as a small tag, the words, and its own Send button. Tap = type it in.
     *  A velvet card with a gold Send. */
    private fun suggestionCard(s: Suggestion, index: Int, last: Boolean = false): View {
        val first = index == 0
        val face: Drawable = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(card, cardLow)).apply {
            cornerRadius = dp(20).toFloat()
            // the first one leads: it gets the pink edge
            setStroke(dp(if (first) 2 else 1), if (first) accentHot else hair)
        }
        val faceRadius = 20
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pressable(face, faceRadius, Color.WHITE)
            setPadding(dp(16), dp(12), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) }
            isClickable = true
            setOnClickListener { svc.insertReply(s.text, send = false, index = index, label = s.tone) }
            setOnLongClickListener { svc.copyToClipboard(s.text, index, s.tone); true }
        }
        val words = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (s.tone.isNotBlank()) words.addView(TextView(ctx).apply {
            text = s.tone; textSize = 12f
            setTextColor(gold)
            typeface = Design.font(600)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { bottomMargin = dp(2) })
        words.addView(TextView(ctx).apply {
            text = s.text; setTextColor(textMain)
            textSize = 16f
            setLineSpacing(0f, 1.22f)
        })
        row.addView(words, LinearLayout.LayoutParams(0, WRAP, 1f))
        val sendSize = 46
        val send = icon(Icon.SEND, goldInk, 22).apply {
            background = pressable(GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(gold) }, 50, goldInk)
            elevation = dpf(4f)
        }
        row.addView(send.apply {
            contentDescription = "Send this reply"
            setOnClickListener { svc.insertReply(s.text, send = true, index = index, label = s.tone) }
        }, LinearLayout.LayoutParams(dp(sendSize), dp(sendSize)).apply { leftMargin = dp(12) })
        return row
    }

    private fun link(i: Icon, label: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = label; setTextColor(textDim); textSize = 13f; typeface = Design.font(500); gravity = Gravity.CENTER_VERTICAL
        setCompoundDrawablesRelative(IconDrawable(ctx, i, textDim, 16).apply { setBounds(0, 0, dp(16), dp(16)) }, null, null, null)
        compoundDrawablePadding = dp(6)
        minHeight = dp(44)
        setPadding(dp(8), 0, dp(10), 0)
        background = pressable(rounded(Color.TRANSPARENT, 14), 14)
        setOnClickListener { onClick() }
    }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

        /** Chip label → tone sent to the AI. The order suits family, friends and everyday chats. */
        val QUICK_TONES = listOf(
            "Best" to "Mix",
            "Friendly" to "Warm",
            "Funny" to "Funny",
            "Confident" to "Confident",
            "Short" to "Short",
            "Say no" to "Say no nicely",
            "Sorry" to "Apologise",
            "Formal" to "Formal",
            "Flirty" to "Flirty"
        )

        /** The same chips for every chat app, except Flirty: it shows only in a dating app, next to Best. */
        fun quickTones(appLabel: String): List<Pair<String, String>> =
            if (!com.wingman.app.core.KnownApps.isDatingLabel(appLabel)) QUICK_TONES.filter { it.second != "Flirty" }
            else QUICK_TONES.sortedBy { if (it.second == "Flirty") 1 else if (it.second == "Mix") 0 else 2 }

        /** The tone the panel starts on: the one picked in Settings, except Flirty where no Flirty chip is offered (any app
         *  but a dating app), which starts on Best (Mix) instead, so the chip that is lit is the tone the replies use. */
        fun startingTone(saved: String, kind: String, appLabel: String): String {
            if (saved != "Flirty") return saved
            val offered = (if (kind == "chat") quickTones(appLabel) else WRITING_TONES).map { it.second }
            return if (saved in offered) saved else "Mix"
        }

        /** For an email, a work message, a review or a post. */
        val WRITING_TONES = listOf(
            "Best" to "Mix",
            "Polite" to "Polite",
            "Professional" to "Professional",
            "Friendly" to "Warm",
            "Short" to "Short",
            "Detailed" to "Detailed and thorough",
            "Sorry" to "Apologise",
            "Say no" to "Say no nicely"
        )
    }

    private fun pill(label: String, selected: Boolean) = TextView(ctx).apply {
        text = label; textSize = 14f; gravity = Gravity.CENTER
        minHeight = dp(40)
        setPadding(dp(16), 0, dp(16), 0)
        stylePill(this, selected)
    }

    private fun stylePill(v: TextView, selected: Boolean) {
        v.background = pressable(when {
            selected -> rounded(accent, chipRadius)
            else -> rounded(chip, 50, hair)
        }, chipRadius, Color.WHITE)
        v.typeface = Design.font(if (selected) 600 else 500)
        v.setTextColor(if (selected) onAccent else textMain)
    }

    /**
     * The panel's surface: aubergine velvet, a shade lighter at the top, with a ribbon of rani pink along the top edge
     * and a light rim all round (the rim is what keeps it apart from a dark chat behind it).
     */
    private inner class PanelBackdrop : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        override fun draw(c: Canvas) {
            val rad = dpf(26f)
            r.set(bounds)
            p.style = Paint.Style.FILL; p.color = Color.BLACK          // full alpha: the gradients below are solid
            p.shader = LinearGradient(0f, r.top, 0f, r.bottom, velvetTop, velvet, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, rad, rad, p)
            // the ribbon
            p.shader = null; p.color = accent
            c.save(); c.clipRect(r.left, r.top, r.right, r.top + dpf(4f))
            c.drawRoundRect(r, rad, rad, p)
            c.restore()
            p.style = Paint.Style.STROKE; p.strokeWidth = dpf(1f); p.color = rim
            r.inset(dpf(0.5f), dpf(0.5f))
            c.drawRoundRect(r, rad, rad, p)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** A reply still being written: a dim card with a soft band of light crossing it. Still when animations are off. */
    private inner class Sheen(index: Int) : Drawable() {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        private val m = Matrix()
        private var t = 0f
        private val light = 0x1AFFFFFF          // a soft white band
        private val anim = if (moves) ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1300; repeatCount = ValueAnimator.INFINITE; interpolator = LinearInterpolator()
            startDelay = index * 140L
            addUpdateListener { t = it.animatedValue as Float; invalidateSelf() }
            start()
        } else null

        fun stop() { anim?.cancel() }

        override fun draw(c: Canvas) {
            val rad = dpf(20f)
            r.set(bounds)
            p.shader = null; p.style = Paint.Style.FILL; p.color = cardLow
            c.drawRoundRect(r, rad, rad, p)
            if (anim != null) {
                val w = r.width()
                p.shader = LinearGradient(0f, 0f, w * 0.5f, 0f, intArrayOf(Color.TRANSPARENT, light, Color.TRANSPARENT), null, Shader.TileMode.CLAMP).also {
                    m.setTranslate(r.left - w * 0.5f + (w * 1.5f) * t, 0f); it.setLocalMatrix(m)
                }
                c.drawRoundRect(r, rad, rad, p)
                p.shader = null
            }
            p.style = Paint.Style.STROKE; p.strokeWidth = dpf(1f); p.color = hair
            r.inset(dpf(0.5f), dpf(0.5f)); c.drawRoundRect(r, rad, rad, p)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
