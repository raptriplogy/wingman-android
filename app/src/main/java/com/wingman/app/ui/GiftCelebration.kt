package com.wingman.app.ui

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.wingman.app.R
import com.wingman.app.core.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * "You've got Wingman Max, free": a confetti burst and a gift card, shown once for each free plan the server gives (the
 * alpha testers' month and the launch offer for new sign-ups). Remembered by the gift's end date, so a new gift shows again.
 */
object GiftCelebration {

    /** Shows the celebration if the plan is a gift this phone hasn't celebrated yet. */
    fun maybeShow(a: AppCompatActivity) {
        if (!Prefs.planGift || Prefs.planProUntil <= System.currentTimeMillis()) return
        if (Prefs.giftCelebrated == Prefs.planProUntil || a.isFinishing || a.isDestroyed) return
        Prefs.giftCelebrated = Prefs.planProUntil
        show(a)
    }

    private fun show(a: AppCompatActivity) {
        val tester = Prefs.giftReason == "tester"
        val until = SimpleDateFormat("d MMMM", Locale.getDefault()).format(Date(Prefs.planProUntil))
        val days = ((Prefs.planProUntil - System.currentTimeMillis() + 43_200_000L) / 86_400_000L).coerceAtLeast(1)   // nearest whole day
        val name = when (Prefs.planName) { "pro" -> "Pro"; "plus" -> "Plus"; else -> "Max" }
        val why = if (tester) "Thanks for helping us test Wingman. Here's $days days of $name on us, no card needed."
                  else "You joined in our first days, so $days days of $name are on us. No card, nothing to cancel."
        val perks = listOf(
            "${Prefs.planLimit.takeIf { it > 0 } ?: 120} replies a day",
            "Auto-reply when you're busy",
            "Replies that sound like you",
        )
        celebrate(a, if (tester) "Thank you, tester" else "Launch gift", "Wingman $name is yours, free", why, perks,
            "Free until $until. It ends by itself.", "Start using $name")
    }

    /** The confetti card: a pill, a headline, a line, an optional list of perks and footnote, and one button that closes it.
     *  Also the Rewards page's "a friend joined" moment. */
    fun celebrate(a: AppCompatActivity, pill: String, headline: String, why: String, perks: List<String> = emptyList(),
                  footnote: String? = null, button: String = "Nice") {
        if (a.isFinishing || a.isDestroyed) return
        val dialog = Dialog(a, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val root = FrameLayout(a).apply { setBackgroundColor(0xCC140418.toInt()) }

        val confetti = ConfettiView(a)

        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Design.rounded(Design.surface(a), a.dp(28).toFloat())
            setPadding(a.dp(24), a.dp(28), a.dp(24), a.dp(20))
            elevation = a.dp(12).toFloat()
        }
        card.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_mark)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) =
                    o.setRoundRect(0, 0, v.width, v.height, v.width * 0.24f)
            }
            clipToOutline = true
        }, LinearLayout.LayoutParams(a.dp(84), a.dp(84)))

        card.addView(Design.pill(a, pill, Design.VIOLET),
            card.lpWrap(16).apply { gravity = Gravity.CENTER_HORIZONTAL })
        card.addView(Design.title(a, headline, Design.T_HEADLINE).apply {
            gravity = Gravity.CENTER
            ViewCompat.setAccessibilityHeading(this, true)
        }, card.lp(12))
        card.addView(Design.body(a, why, Design.T_BODY).apply {
            gravity = Gravity.CENTER
            setTextColor(Design.textDim(a))
        }, card.lp(8))

        if (perks.isNotEmpty()) {
        val list = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.rounded(Design.tint(a), a.dp(Design.radius(18)).toFloat())
            setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12))
        }
        perks.forEach { p ->
            val line = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(ImageView(a).apply { setImageDrawable(IconDrawable(a, Icon.CHECK, Design.pinkText(a), 20)) },
                LinearLayout.LayoutParams(a.dp(20), a.dp(20)).apply { marginEnd = a.dp(10) })
            line.addView(Design.body(a, p, Design.T_BODY))
            list.addView(line, list.lp(4))
        }
        card.addView(list, card.lp(16))
        }
        if (footnote != null) card.addView(Design.body(a, footnote, Design.T_SMALL).apply {
            gravity = Gravity.CENTER
            setTextColor(Design.textDim(a))
        }, card.lp(12))
        card.addView(Design.primaryButton(a, button) { dialog.dismiss() }, card.lp(16))

        root.addView(card, FrameLayout.LayoutParams(MATCH, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER).apply {
            marginStart = a.dp(20); marginEnd = a.dp(20)
        })
        root.addView(confetti, FrameLayout.LayoutParams(MATCH, MATCH))      // over the card, so the burst is seen
        confetti.isClickable = false
        root.setOnClickListener { dialog.dismiss() }
        card.setOnClickListener { }          // taps on the card don't close it

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        }
        dialog.setOnDismissListener { confetti.stop() }
        dialog.show()

        // the card settles in, the confetti bursts (the confetti is the one flourish)
        card.scaleX = 0.94f; card.scaleY = 0.94f; card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(380)
            .setInterpolator(android.view.animation.DecelerateInterpolator(2f)).start()
        root.post {
            root.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
            confetti.burst()
        }
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT

    /** Confetti in the brand's colours: one burst from the top centre, then it drifts down and fades. Off when the phone's
     *  animations are switched off (a few still pieces instead). */
    private class ConfettiView(ctx: Context) : View(ctx) {
        private class Bit(var x: Float, var y: Float, var vx: Float, var vy: Float, var rot: Float, val spin: Float,
                          val w: Float, val h: Float, val color: Int, val round: Boolean)

        private val colors = intArrayOf(Design.VIOLET, Design.PINK, Design.AMBER, 0xFFFFFFFF.toInt(), Design.GREEN, 0xFF8B5CF6.toInt())
        private val bits = mutableListOf<Bit>()
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var anim: ValueAnimator? = null
        private var fade = 1f

        private fun animationsOff() =
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

        fun burst() {
            val d = resources.displayMetrics.density
            val cx = width / 2f
            val cy = height * 0.42f
            val still = animationsOff()
            repeat(if (still) 24 else 140) {
                val angle = Random.nextDouble(Math.PI * 1.05, Math.PI * 1.95)    // upward fan
                val speed = Random.nextDouble(9.0, 26.0).toFloat() * d
                bits += Bit(
                    x = if (still) Random.nextFloat() * width else cx,
                    y = if (still) Random.nextFloat() * height * 0.4f else cy,
                    vx = (cos(angle) * speed).toFloat(), vy = (sin(angle) * speed).toFloat(),
                    rot = Random.nextFloat() * 360f, spin = Random.nextFloat() * 14f - 7f,
                    w = (4 + Random.nextFloat() * 6) * d, h = (8 + Random.nextFloat() * 8) * d,
                    color = colors[Random.nextInt(colors.size)], round = Random.nextInt(4) == 0,
                )
            }
            if (still) { invalidate(); return }
            anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 4200
                interpolator = LinearInterpolator()
                addUpdateListener { va ->
                    val t = va.animatedFraction
                    fade = if (t < 0.7f) 1f else 1f - (t - 0.7f) / 0.3f
                    val g = 0.42f * d
                    bits.forEach { b ->
                        b.vy += g; b.vx *= 0.985f; b.vy *= 0.985f
                        b.x += b.vx; b.y += b.vy; b.rot += b.spin
                    }
                    invalidate()
                }
                start()
            }
        }

        fun stop() { anim?.cancel() }

        override fun onDraw(canvas: Canvas) {
            paint.alpha = (fade * 255).toInt()
            bits.forEach { b ->
                paint.color = b.color
                paint.alpha = (fade * 255).toInt()
                canvas.save()
                canvas.translate(b.x, b.y)
                canvas.rotate(b.rot)
                if (b.round) canvas.drawCircle(0f, 0f, b.w / 2, paint)
                else canvas.drawRoundRect(-b.w / 2, -b.h / 2, b.w / 2, b.h / 2, b.w / 4, b.w / 4, paint)
                canvas.restore()
            }
        }
    }
}
