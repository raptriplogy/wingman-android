package com.wingman.app.ui

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.StateListDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.wingman.app.core.Gender
import com.wingman.app.core.Memory
import com.wingman.app.core.Prefs
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch

/** Small helpers so every screen is built in code, from the same few parts, without XML layouts. */

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun LinearLayout.lp(top: Int = 0) = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = context.dp(top) }
fun LinearLayout.lpWrap(top: Int = 0) = LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = context.dp(top) }

fun Context.column(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    val e = Design.shapes().edge
    setPadding(dp(e), dp(12), dp(e), dp(32))
}

// ------------------------------------------------------------------------------------------------ text

/** Screen title. */
fun LinearLayout.h1(text: String): TextView = Design.title(context, text, Design.T_DISPLAY).also { addView(it, lp(4)) }

/** A heading inside a screen. */
fun LinearLayout.section(text: String): TextView = Design.title(context, text, Design.T_TITLE).also { addView(it, lp(32)) }

/** The small label above a group of rows. */
fun LinearLayout.groupLabel(text: String): TextView = TextView(context).apply {
    this.text = text; textSize = Design.T_SMALL; typeface = Design.font(600)
    setTextColor(Design.textDim(context))
    setPadding(context.dp(4), 0, context.dp(4), 0)
}.also { addView(it, lp(28)) }

fun LinearLayout.note(text: String): TextView = Design.body(context, text, Design.T_SMALL).also { addView(it, lp(8)) }

fun LinearLayout.body(text: String): TextView = Design.body(context, text, Design.T_BODY).also { addView(it, lp(8)) }

fun LinearLayout.status(): TextView = TextView(context).apply {
    textSize = Design.T_SMALL; setTextColor(Design.text(context)); setLineSpacing(0f, 1.25f)
}.also { addView(it, lp(12)) }

// ------------------------------------------------------------------------------------------------ buttons

/** A secondary action. */
fun LinearLayout.button(text: String, onClick: () -> Unit): Button =
    Design.tonalButton(context, text, onClick).also { addView(it, lp(12)) }

/** The main action. */
fun LinearLayout.bigButton(text: String, onClick: () -> Unit): Button =
    Design.primaryButton(context, text, onClick).also { addView(it, lp(16)) }

fun LinearLayout.textButton(text: String, onClick: () -> Unit): Button =
    Design.ghostButton(context, text, onClick).also { addView(it, lp(4)) }

// ------------------------------------------------------------------------------------------------ inputs

/** A text box in Wingman's look: white, rounded, with a pink edge while you type in it. */
fun EditText.styleInput() {
    val r = context.dp(Design.shapes().input).toFloat()
    background = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), Design.rounded(Design.surface(context), r, Design.accent(context), context.dp(2)))
        addState(intArrayOf(), Design.rounded(Design.surface(context), r, Design.outlineStrong(context), context.dp(1)))
    }
    setPadding(context.dp(16), context.dp(14), context.dp(16), context.dp(14))
    textSize = Design.T_BODY
    typeface = Design.font(400)
    setTextColor(Design.text(context))
    setHintTextColor((Design.textDim(context) and 0x00FFFFFF) or 0xB3000000.toInt())
    minimumHeight = context.dp(52)
}

fun Context.input(
    value: String, hint: String = "", multiline: Boolean = false, password: Boolean = false, number: Boolean = false
): EditText = EditText(this).apply {
    setText(value)
    this.hint = hint
    inputType = when {
        password -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        number -> InputType.TYPE_CLASS_NUMBER
        multiline -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
    }
    if (multiline) { minLines = 2; maxLines = 8; gravity = Gravity.TOP or Gravity.START }
    styleInput()
}

fun LinearLayout.field(
    label: String,
    value: String,
    hint: String = "",
    multiline: Boolean = false,
    password: Boolean = false,
    number: Boolean = false
): EditText {
    addView(TextView(context).apply {
        text = label; textSize = Design.T_SMALL; typeface = Design.font(500)
        setTextColor(Design.text(context)); setLineSpacing(0f, 1.2f)
    }, lp(16))
    return context.input(value, hint, multiline, password, number).also { addView(it, lp(8)) }
}

fun LinearLayout.toggle(label: String, checked: Boolean, onChange: ((Boolean) -> Unit)? = null): MaterialSwitch =
    MaterialSwitch(context).apply {
        text = label; isChecked = checked; textSize = Design.T_BODY
        setTextColor(Design.text(context))
        minHeight = context.dp(56); minimumHeight = context.dp(56)
        if (onChange != null) setOnCheckedChangeListener { _, c -> onChange(c) }
    }.also { addView(it, lp(8)) }

fun LinearLayout.check(label: String, checked: Boolean): CheckBox =
    MaterialCheckBox(context).apply {
        text = label; isChecked = checked; textSize = Design.T_BODY
        setTextColor(Design.text(context))
        minHeight = context.dp(48); minimumHeight = context.dp(48)
    }.also { addView(it, lp(4)) }

// ------------------------------------------------------------------------------------------------ containers

/** A rounded white card that holds one thing. */
fun LinearLayout.card(top: Int = 16): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
    background = Design.cardBackground(context)
}.also { addView(it, lp(top)) }

/** A marigold-washed card for something that needs doing: a warning mark, what to do, and (added by the caller) its button. */
fun LinearLayout.notice(title: String, text: String, top: Int = 16): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    setPadding(context.dp(20), context.dp(20), context.dp(20), context.dp(20))
    background = Design.rounded(Design.warnBg(context), context.dp(Design.shapes().card).toFloat())
    val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    head.addView(ImageView(context).apply { setImageDrawable(IconDrawable(context, Icon.WARN, Design.text(context), 22)) },
        LinearLayout.LayoutParams(context.dp(22), context.dp(22)).apply { marginEnd = context.dp(10) })
    head.addView(Design.title(context, title, Design.T_TITLE), LinearLayout.LayoutParams(0, WRAP, 1f))
    addView(head, lp(0))
    addView(Design.body(context, text, 15f).apply { setTextColor(Design.text(context)) }, lp(8))
}.also { addView(it, lp(top)) }

/** A rounded group of rows, with hairlines between them. */
fun LinearLayout.group(top: Int = 12): LinearLayout = LinearLayout(context).apply {
    orientation = LinearLayout.VERTICAL
    background = Design.cardBackground(context, radiusDp = Design.shapes().group)
    clipToOutline = true
    showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    dividerDrawable = GradientDrawable().apply { setColor(Design.outline(context)); setSize(1, context.dp(1)) }
    dividerPadding = context.dp(16)
}.also { addView(it, lp(top)) }

/** One row of a [group]: a title, an optional line under it, an optional value on the right. */
class Row(val view: LinearLayout, private val titleView: TextView, private val subView: TextView, private val valueView: TextView) {
    var title: String
        get() = titleView.text.toString()
        set(v) { titleView.text = v }
    var subtitle: String?
        get() = subView.text.toString()
        set(v) { subView.text = v.orEmpty(); subView.visibility = if (v.isNullOrBlank()) View.GONE else View.VISIBLE }
    var value: String?
        get() = valueView.text.toString()
        set(v) { valueView.text = v.orEmpty(); valueView.visibility = if (v.isNullOrBlank()) View.GONE else View.VISIBLE }
    var visible: Boolean
        get() = view.visibility == View.VISIBLE
        set(v) { view.visibility = if (v) View.VISIBLE else View.GONE }
    /** Title and line under it on one line each, for lists of chats. */
    fun oneLine() = apply { listOf(titleView, subView).forEach { it.maxLines = 1; it.ellipsize = TextUtils.TruncateAt.END } }
}

private fun LinearLayout.rowShell(title: String, subtitle: String?, color: Int?): Triple<LinearLayout, TextView, TextView> {
    val ctx = context
    val row = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ctx.dp(Design.shapes().rowH)
        setPadding(ctx.dp(16), ctx.dp(12), ctx.dp(16), ctx.dp(12))
    }
    val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    val t = TextView(ctx).apply {
        text = title; textSize = Design.T_BODY; setTextColor(color ?: Design.text(ctx)); setLineSpacing(0f, 1.15f)
    }
    val s = TextView(ctx).apply {
        textSize = Design.T_SMALL; setTextColor(Design.textDim(ctx)); setLineSpacing(0f, 1.2f)
        text = subtitle.orEmpty(); visibility = if (subtitle.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    texts.addView(t, LinearLayout.LayoutParams(MATCH, WRAP))
    texts.addView(s, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ctx.dp(2) })
    row.addView(texts, LinearLayout.LayoutParams(0, WRAP, 1f))
    addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
    return Triple(row, t, s)
}

private fun View.makePressable(onClick: () -> Unit) {
    background = RippleDrawable(
        ColorStateList.valueOf((Design.text(context) and 0x00FFFFFF) or 0x1A000000), null, ColorDrawable(Color.WHITE)
    )
    isClickable = true; isFocusable = true
    setOnClickListener { onClick() }
}

fun LinearLayout.row(
    title: String, subtitle: String? = null, value: String? = null,
    chevron: Boolean = true, color: Int? = null, onClick: (() -> Unit)? = null
): Row {
    val ctx = context
    val (row, t, s) = rowShell(title, subtitle, color)
    val v = TextView(ctx).apply {
        textSize = 15f; setTextColor(Design.textDim(ctx))
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.END
        maxWidth = ctx.dp(150)
        text = value.orEmpty(); visibility = if (value.isNullOrBlank()) View.GONE else View.VISIBLE
    }
    row.addView(v, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(12) })
    if (chevron && onClick != null) row.addView(
        ImageView(ctx).apply { setImageDrawable(IconDrawable(ctx, Icon.CHEVRON, Design.textDim(ctx), 20)) },
        LinearLayout.LayoutParams(ctx.dp(20), ctx.dp(20)).apply { marginStart = ctx.dp(4) }
    )
    if (onClick != null) row.makePressable(onClick)
    return Row(row, t, s, v)
}

/** A row with a switch; tapping anywhere on the row flips it. */
fun LinearLayout.switchRow(title: String, subtitle: String? = null, checked: Boolean, onChange: (Boolean) -> Unit): MaterialSwitch {
    val ctx = context
    val (row, _, _) = rowShell(title, subtitle, null)
    val sw = MaterialSwitch(ctx).apply {
        isChecked = checked
        contentDescription = title
        setOnCheckedChangeListener { _, c -> onChange(c) }
    }
    row.addView(sw, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ctx.dp(12) })
    row.makePressable { sw.toggle() }
    return sw
}

// ------------------------------------------------------------------------------------------------ screens

/**
 * Puts [col] on screen in a scroller, clear of the status bar, the navigation bar and the keyboard (Android 15+ draws
 * apps edge to edge). [back] adds the back arrow of a screen opened from another one.
 */
fun Activity.setScrollContent(col: LinearLayout, back: Boolean = false) {
    val root = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Design.bg(this@setScrollContent))
    }
    if (back) {
        val bar = FrameLayout(this)
        bar.addView(ImageView(this).apply {
            setImageDrawable(IconDrawable(context, Icon.BACK, Design.text(context)))
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Back"
            background = RippleDrawable(ColorStateList.valueOf((Design.text(context) and 0x00FFFFFF) or 0x1F000000), null, null)
                .apply { radius = dp(24) }
            isClickable = true; isFocusable = true
            setOnClickListener { (this@setScrollContent as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() ?: finish() }
        }, FrameLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(8) })
        root.addView(bar, LinearLayout.LayoutParams(MATCH, dp(52)))
        col.setPadding(col.paddingLeft, 0, col.paddingRight, col.paddingBottom)
    }
    val sv = ScrollView(this).apply {
        addView(col)
        clipToPadding = false
        isVerticalScrollBarEnabled = false
    }
    root.addView(sv, LinearLayout.LayoutParams(MATCH, 0, 1f))
    setContentView(root)
    ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
        val b = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
        v.setPadding(b.left, b.top, b.right, b.bottom); insets
    }
}

// ------------------------------------------------------------------------------------------------ dialogs

fun Context.pickOne(title: String, options: List<String>, selected: Int, onPick: (Int) -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setSingleChoiceItems(options.toTypedArray(), selected) { d, which -> onPick(which); d.dismiss() }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Before Android's "Digital assistant app" screen: a guide to the two taps there, which checks it worked on return. */
fun Context.openAssistantSettings() {
    startActivity(android.content.Intent(this, AssistantGuideActivity::class.java)
        .apply { if (this@openAssistantSettings !is android.app.Activity) addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK) })
}

/** "Continue with Google", in Google's own button style: white (dark: near-black), the four-colour G, dark text. */
fun Context.googleButton(text: String = "Continue with Google", onClick: () -> Unit) =
    com.google.android.material.button.MaterialButton(this).apply {
        this.text = text; isAllCaps = false; textSize = Design.T_BODY; typeface = Design.font(600); letterSpacing = 0f
        cornerRadius = dp(Design.shapes().button); minHeight = dp(Design.shapes().buttonH); minimumHeight = dp(Design.shapes().buttonH); insetTop = 0; insetBottom = 0
        stateListAnimator = null; elevation = 0f
        backgroundTintList = android.content.res.ColorStateList.valueOf(if (Design.isDark(context)) 0xFF131314.toInt() else 0xFFFFFFFF.toInt())
        setTextColor(if (Design.isDark(context)) 0xFFE3E3E3.toInt() else 0xFF1F1F1F.toInt())
        strokeColor = android.content.res.ColorStateList.valueOf(if (Design.isDark(context)) 0xFF8E918F.toInt() else 0xFF747775.toInt())
        strokeWidth = dp(1)
        icon = androidx.core.content.ContextCompat.getDrawable(context, com.wingman.app.R.drawable.ic_google)
        iconTint = null; iconSize = dp(20); iconPadding = dp(12)
        iconGravity = com.google.android.material.button.MaterialButton.ICON_GRAVITY_TEXT_START
        setOnClickListener { onClick() }
    }

fun Context.pickMany(title: String, options: List<String>, checked: BooleanArray, onDone: (BooleanArray) -> Unit) {
    val state = checked.copyOf()
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMultiChoiceItems(options.toTypedArray(), state) { _, which, on -> state[which] = on }
        .setPositiveButton("Done") { _, _ -> onDone(state) }
        .setNegativeButton("Cancel", null)
        .show()
}

fun Context.editText(
    title: String, value: String, hint: String = "", message: String? = null,
    multiline: Boolean = false, number: Boolean = false, yes: String = "Save", onSave: (String) -> Unit
) {
    val box = input(value, hint, multiline = multiline, number = number).apply { setSelection(text.length) }
    val wrap = FrameLayout(this).apply {
        setPadding(dp(24), dp(12), dp(24), 0)
        addView(box, FrameLayout.LayoutParams(MATCH, WRAP))
    }
    val d = MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .apply { if (message != null) setMessage(message) }
        .setView(wrap)
        .setPositiveButton(yes) { _, _ -> onSave(box.text.toString()) }
        .setNegativeButton("Cancel", null)
        .create()
    d.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    d.show()
    box.requestFocus()
}

fun Context.confirm(title: String, message: String, yes: String, no: String = "Cancel", onYes: () -> Unit) {
    MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setMessage(message)
        .setPositiveButton(yes) { _, _ -> onYes() }
        .setNegativeButton(no, null)
        .show()
}

// ------------------------------------------------------------------------------------------------ I write as

/** Settings > I write as, and the same choice on Teach my style: how replies speak about the user in Hindi and Hinglish. */
fun Context.pickWriteAs(onDone: () -> Unit) {
    val codes = listOf(Gender.AUTO, Gender.WOMAN, Gender.MAN, Gender.NEUTRAL)
    val guess = Gender.guess(Prefs.styleSamples + Memory.sentTexts())
    val auto = "From my messages" + when (guess) {
        Gender.WOMAN -> " (now: woman)"
        Gender.MAN -> " (now: man)"
        else -> " (not clear yet)"
    }
    val labels = listOf(auto, "Woman (“kar rahi hu”)", "Man (“kar raha hu”)", "Don't show it")
    pickOne("How should replies talk about you?", labels, codes.indexOf(Prefs.myGender).coerceAtLeast(0)) {
        Prefs.myGender = codes[it]; onDone()
    }
}

fun writeAsLabel(): String = when (Prefs.myGender) {
    Gender.WOMAN -> "Woman"
    Gender.MAN -> "Man"
    Gender.NEUTRAL -> "Not shown"
    else -> when (Gender.guess(Prefs.styleSamples + Memory.sentTexts())) {
        Gender.WOMAN -> "Woman (auto)"
        Gender.MAN -> "Man (auto)"
        else -> "Not set"
    }
}

// ------------------------------------------------------------------------------------------------ 18 or older

/**
 * "Are you 18 or older?": asked once (onboarding, or before signing in or paying if this phone never answered). Yes is
 * kept on the phone and sent to the server (POST /wingman/age, which keeps the words agreed to); no ends there.
 */
fun androidx.appcompat.app.AppCompatActivity.requireAge(then: () -> Unit) {
    if (Prefs.ageConfirmedAt > 0) { then(); return }
    MaterialAlertDialogBuilder(this)
        .setTitle("Are you 18 or older?")
        .setMessage("Wingman uses AI to help write personal messages, so it's only for adults.")
        .setPositiveButton("Yes, I'm 18 or older") { _, _ ->
            Prefs.ageConfirmedAt = System.currentTimeMillis()
            lifecycleScope.launch { runCatching { com.wingman.app.core.Voxtale.confirmAge() } }
            then()
        }
        .setNegativeButton("No, I'm under 18") { _, _ ->
            android.widget.Toast.makeText(this, "Wingman is for adults. See you when you're 18.", android.widget.Toast.LENGTH_LONG).show()
        }
        .show()
}
