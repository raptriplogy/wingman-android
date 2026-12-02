package com.wingman.app.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.view.Gravity
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.wingman.app.R

/**
 * Wingman's design system: one place for colours, type, shapes and buttons, in Wingman's look ([Look]: Classic).
 * The colours are the brand's, in res/values/colors.xml and values-night. Every screen asks here.
 *
 * House rules: spacing on a 4dp grid; weights 400, 500 and 600 (hierarchy comes from size and colour);
 * flat fills, no hue-to-hue gradients and no coloured glows; one colour marks the one main action.
 */
object Design {
    /** The colours of one look in one theme (light or dark). */
    data class Palette(
        val bg: Int, val surface: Int, val raised: Int,
        /** Soft fills: tonal buttons, chips, the selected tab, a meter's track. */
        val tint: Int,
        val text: Int, val textDim: Int, val muted: Int,
        val outline: Int, val outlineStrong: Int,
        /** The one main action, what's chosen, a meter's fill. */
        val accent: Int, val onAccent: Int,
        /** The accent as small text (passes 4.5:1 on the page). */
        val accentText: Int,
        /** Text on a tonal button. */
        val tonalText: Int,
        val warnBg: Int, val good: Int, val danger: Int,
        val navOn: Int, val navIndicator: Int
    )

    /** The shapes of one look, in dp. */
    data class Shapes(
        val card: Int, val group: Int, val button: Int, val buttonH: Int, val chip: Int, val input: Int,
        val cardStroke: Boolean, val rowH: Int, val edge: Int
    )

    // Brand constants of Classic (status dots and the confetti).
    const val VIOLET_DEEP = 0xFF26092F.toInt()  // aubergine ink
    const val PINK = 0xFFFF4F9A.toInt()
    const val GREEN = 0xFF22B07D.toInt()
    const val AMBER = 0xFFFFB400.toInt()       // marigold
    const val RED = 0xFFE5484D.toInt()
    /** The accent: rani pink. */
    val VIOLET: Int get() = palette(app).accent

    private lateinit var app: Context
    fun init(ctx: Context) { app = ctx.applicationContext }

    val look: Look get() = Looks.current

    fun isDark(ctx: Context) =
        (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun c(ctx: Context, id: Int) = ContextCompat.getColor(ctx, id)

    fun palette(ctx: Context, l: Look = look): Palette = palette(ctx, l, isDark(ctx))

    fun palette(ctx: Context, l: Look, dark: Boolean): Palette = when (l) {
        Look.CLASSIC -> Palette(
            bg = c(ctx, R.color.paper), surface = c(ctx, R.color.surface), raised = c(ctx, R.color.tint), tint = c(ctx, R.color.tint),
            text = c(ctx, R.color.ink), textDim = c(ctx, R.color.ink_dim), muted = c(ctx, R.color.ink_dim),
            outline = c(ctx, R.color.outline), outlineStrong = c(ctx, R.color.outline_strong),
            accent = 0xFFDB0A70.toInt(), onAccent = Color.WHITE, accentText = c(ctx, R.color.pink_text), tonalText = c(ctx, R.color.pink_text),
            warnBg = c(ctx, R.color.warn_bg), good = c(ctx, R.color.good_text), danger = c(ctx, R.color.danger_text),
            navOn = c(ctx, R.color.pink_text), navIndicator = c(ctx, R.color.tint)
        )
    }

    fun shapes(l: Look = look): Shapes = when (l) {
        Look.CLASSIC -> Shapes(card = 24, group = 20, button = 28, buttonH = 56, chip = 50, input = 14, cardStroke = true, rowH = 60, edge = 20)
    }

    /** A corner radius drawn for Classic, as it is. */
    fun radius(classicDp: Int): Int = classicDp

    fun bg(ctx: Context) = palette(ctx).bg
    fun surface(ctx: Context) = palette(ctx).surface
    fun raised(ctx: Context) = palette(ctx).raised
    /** Soft tint: soft buttons, chips, the selected tab. */
    fun tint(ctx: Context) = palette(ctx).tint
    fun text(ctx: Context) = palette(ctx).text
    fun textDim(ctx: Context) = palette(ctx).textDim
    fun muted(ctx: Context) = palette(ctx).muted
    fun outline(ctx: Context) = palette(ctx).outline
    fun outlineStrong(ctx: Context) = palette(ctx).outlineStrong
    fun accent(ctx: Context) = palette(ctx).accent
    fun onAccent(ctx: Context) = palette(ctx).onAccent
    /** The accent as small text: passes 4.5:1 on the page and on the tint. (Its old name: Classic's pink text.) */
    fun pinkText(ctx: Context) = palette(ctx).accentText
    fun warnBg(ctx: Context) = palette(ctx).warnBg
    fun goodText(ctx: Context) = palette(ctx).good
    fun dangerText(ctx: Context) = palette(ctx).danger

    // ---- Type: the phone's own sans, five sizes. Sizes are sp, so they follow the
    // system font size.
    const val T_DISPLAY = 30f   // screen titles
    const val T_HEADLINE = 24f  // the status card
    const val T_TITLE = 18f     // card titles
    const val T_BODY = 16f      // rows, body
    const val T_SMALL = 14f     // supporting lines
    const val T_LABEL = 13f     // chips, group labels

    private fun systemFont(weight: Int): Typeface = when {
        Build.VERSION.SDK_INT >= 28 -> Typeface.create(Typeface.DEFAULT, weight, false)
        weight >= 600 -> Typeface.create("sans-serif-medium", Typeface.BOLD)
        weight >= 500 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        else -> Typeface.DEFAULT
    }

    /** The reading face at a real weight (400, 500 or 600). */
    fun font(weight: Int, l: Look = look): Typeface = when (l) {
        Look.CLASSIC -> systemFont(weight)
    }

    /** Titles, figures, prices: the system sans at 600. */
    fun display(l: Look = look): Typeface = when (l) {
        Look.CLASSIC -> systemFont(600)
    }

    /** The face on buttons: the reading face at 600. */
    fun buttonFont(l: Look = look): Typeface = font(600, l)

    /** Reading text's line spacing: 1.25 of the system sans. */
    fun lineMult(l: Look = look) = 1.25f

    fun rounded(color: Int, radiusPx: Float, stroke: Int? = null, strokePx: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radiusPx
        if (stroke != null) setStroke(strokePx, stroke)
    }

    /** A card's background: the surface with a hairline. */
    fun cardBackground(ctx: Context, color: Int = surface(ctx), radiusDp: Int = shapes().card): GradientDrawable {
        val s = shapes()
        return rounded(color, ctx.dp(radiusDp).toFloat(), if (s.cardStroke) outline(ctx) else null, ctx.dp(1))
    }

    /** [content] with a touch ripple clipped to the same rounded shape. */
    fun pressable(ctx: Context, content: Drawable?, radiusPx: Float): Drawable =
        RippleDrawable(ColorStateList.valueOf((text(ctx) and 0x00FFFFFF) or 0x1F000000), content, rounded(Color.WHITE, radiusPx))

    fun title(ctx: Context, s: String, size: Float = 28f) = TextView(ctx).apply {
        text = s; setTextColor(text(ctx))
        typeface = display()
        textSize = size
        letterSpacing = if (size >= 22f) -0.02f else 0f
        setLineSpacing(0f, 1.08f)
    }

    fun body(ctx: Context, s: String, size: Float = T_BODY) = TextView(ctx).apply {
        text = s; textSize = size; setTextColor(textDim(ctx))
        typeface = font(400)
        setLineSpacing(0f, lineMult())
    }

    private fun baseButton(ctx: Context, label: String, onClick: () -> Unit) = MaterialButton(ctx).apply {
        val s = shapes()
        text = label; isAllCaps = false; textSize = T_BODY
        typeface = buttonFont(); letterSpacing = 0f
        cornerRadius = ctx.dp(s.button)
        minHeight = ctx.dp(s.buttonH); minimumHeight = ctx.dp(s.buttonH)
        insetTop = 0; insetBottom = 0
        stateListAnimator = null; elevation = 0f
        setPadding(ctx.dp(20), ctx.dp(8), ctx.dp(20), ctx.dp(8))
        setOnClickListener { onClick() }
    }

    /** The one main action of a card or screen: filled with the accent. */
    fun primaryButton(ctx: Context, label: String, onClick: () -> Unit) = baseButton(ctx, label, onClick).apply {
        backgroundTintList = ColorStateList.valueOf(accent(ctx))
        setTextColor(onAccent(ctx))
        rippleColor = ColorStateList.valueOf((onAccent(ctx) and 0x00FFFFFF) or 0x33000000)
    }

    /** A secondary action: the soft tint with the accent as text. */
    fun tonalButton(ctx: Context, label: String, onClick: () -> Unit) = baseButton(ctx, label, onClick).apply {
        backgroundTintList = ColorStateList.valueOf(tint(ctx))
        setTextColor(palette(ctx).tonalText)
        rippleColor = ColorStateList.valueOf((palette(ctx).tonalText and 0x00FFFFFF) or 0x29000000)
        minHeight = ctx.dp(52); minimumHeight = ctx.dp(52)
    }

    /** On the pink status card: white with pink text. */
    fun onPinkButton(ctx: Context, label: String, onClick: () -> Unit) = baseButton(ctx, label, onClick).apply {
        backgroundTintList = ColorStateList.valueOf(Color.WHITE)
        setTextColor(0xFFC8085F.toInt())
        rippleColor = ColorStateList.valueOf(0x29DB0A70)
    }

    fun ghostButton(ctx: Context, label: String, onClick: () -> Unit) = MaterialButton(
        ctx, null, com.google.android.material.R.attr.borderlessButtonStyle
    ).apply {
        text = label; isAllCaps = false; textSize = 15f; letterSpacing = 0f
        typeface = font(500)
        setTextColor(textDim(ctx))
        rippleColor = ColorStateList.valueOf((text(ctx) and 0x00FFFFFF) or 0x1F000000)
        minHeight = ctx.dp(48); minimumHeight = ctx.dp(48)
        setOnClickListener { onClick() }
    }

    fun pill(ctx: Context, label: String, color: Int) = TextView(ctx).apply {
        text = label; textSize = T_LABEL
        typeface = font(600)
        gravity = Gravity.CENTER
        setPadding(ctx.dp(12), ctx.dp(6), ctx.dp(12), ctx.dp(6))
        val r = ctx.dp(shapes().chip).toFloat()
        // The accent reads as accent text on the soft tint; other colours keep their own soft wash.
        if (color == VIOLET) {
            setTextColor(pinkText(ctx)); background = rounded(tint(ctx), r)
        } else {
            setTextColor(if (color == GREEN) goodText(ctx) else color)
            background = rounded((color and 0x00FFFFFF) or 0x22000000, r)
        }
    }
}
