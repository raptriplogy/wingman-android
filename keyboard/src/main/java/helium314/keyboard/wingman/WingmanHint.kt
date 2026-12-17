package helium314.keyboard.wingman

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.common.Colors

/**
 * The words that say what the Wingman key does. A logo alone is easy to miss, and the strip is empty anyway while
 * nothing is typed, so there the key grows into the Wink + "Write with AI", at the right edge where the key sits. Once words are typed the suggestions take the strip back and the
 * key is just the logo again.
 *
 * The logo is the app icon in its pink circle, so the pill is outlined in the same rani pink with a faint wash of it
 * behind; the words keep the toolbar's text colour, so they read in light, dark and Material You themes.
 */
object WingmanHint {
    private const val RANI = 0xFFDB0A70.toInt()
    private const val MARIGOLD = 0xFFFFB400.toInt()

    /** [update] is WingmanUpdate.state: "available" adds an "Update available" pill on the left; "required" turns the
     *  Write with AI pill into "Update Wingman to keep using AI" (replies don't work on a build the server refuses). */
    /** [showWrite] false: no "Write with AI" pill (the small key does that); a required update's pill still shows. */
    fun make(c: Context, colors: Colors, update: String = "", onUpdate: () -> Unit = {}, showWrite: Boolean = true, onTap: () -> Unit): View {
        val d = c.resources.displayMetrics.density
        fun dp(v: Int) = (v * d).toInt()
        val ink = colors.get(ColorType.TOOL_BAR_KEY)
        fun alpha(a: Int) = (ink and 0x00FFFFFF) or (a shl 24)
        val shape = GradientDrawable().apply {
            cornerRadius = dp(17).toFloat(); setColor(if (update == "required") RANI else 0x14DB0A70); setStroke(dp(1), RANI)
        }
        val pill = LinearLayout(c).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), 0, dp(16), 0)
            background = RippleDrawable(ColorStateList.valueOf(alpha(0x33)), shape, null)
            isClickable = true; isFocusable = true
            contentDescription = if (update == "required") "Update Wingman to keep using AI" else "Write with AI (Wingman)"
            setOnClickListener { if (update == "required") onUpdate() else onTap() }
            addView(ImageView(c).apply {
                setImageResource(R.drawable.ic_wingman)
            }, LinearLayout.LayoutParams(dp(24), dp(24)).apply { rightMargin = dp(8) })
            addView(TextView(c).apply {
                text = if (update == "required") "Update Wingman to keep using AI" else "Write with AI"
                textSize = 14f; setTextColor(if (update == "required") 0xFFFFFFFF.toInt() else ink); maxLines = 1
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            })
        }
        return LinearLayout(c).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            if (update == "available" || update == "downloading" || update == "ready") {
                // an update: a quiet pill on the left, marigold dot (the brand's second colour) + the words. "downloading"
                // (Play is fetching it in the background) can't be tapped; "ready" restarts Wingman to install it
                val words = when (update) { "downloading" -> "Updating Wingman…"; "ready" -> "Update ready · Restart"; else -> "Update available" }
                addView(LinearLayout(c).apply {
                    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), 0, dp(14), 0)
                    background = RippleDrawable(ColorStateList.valueOf(alpha(0x33)), GradientDrawable().apply {
                        cornerRadius = dp(17).toFloat(); setColor(alpha(0x0F)); setStroke(dp(1), alpha(0x40))
                    }, null)
                    isClickable = update != "downloading"; isFocusable = isClickable
                    contentDescription = words
                    if (update != "downloading") setOnClickListener { onUpdate() }
                    addView(View(c).apply {
                        background = GradientDrawable().apply { setShape(GradientDrawable.OVAL); setColor(MARIGOLD) }
                    }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { rightMargin = dp(8) })
                    addView(TextView(c).apply {
                        text = words; textSize = 13f; setTextColor(ink); maxLines = 1
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    })
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { leftMargin = dp(6) })
                addView(View(c), LinearLayout.LayoutParams(0, 1, 1f))       // pushes Write with AI to the right edge
            }
            if (showWrite || update == "required")
                addView(pill, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { rightMargin = dp(6) })
        }
    }
}
