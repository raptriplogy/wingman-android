package com.wingman.app.ui

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.wingman.app.R

/**
 * "Confirm your plan": the last look before payment opens. It says what they get, what it costs (in the Play build with
 * Google Play's fee as its own line when Play's price is higher than Wingman's), the total, and how it renews.
 * "Confirm and pay" is the buyer's yes to that, auto-renewal included, so the renewal line is always on the sheet.
 */
object PlanSummarySheet {

    /**
     * What the sheet shows. [price] is Wingman's own price ("₹99"), [fee] Google Play's part ("₹20") or null for no fee
     * line, [total] what they pay ("₹119"). [monthly] plans renew; the Week Pass doesn't. [payNote] goes under the button.
     */
    class Summary(
        val name: String, val perks: List<String>, val price: String, val fee: String?, val total: String,
        val monthly: Boolean, val payNote: String?
    )

    fun show(a: AppCompatActivity, s: Summary, onConfirm: () -> Unit) {
        if (a.isFinishing || a.isDestroyed) return
        val dialog = BottomSheetDialog(a, R.style.ThemeOverlay_Wingman_Sheet)
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(24), 0, a.dp(24), a.dp(12))
        }
        val per = if (s.monthly) " / month" else ""

        col.addView(View(a).apply { background = Design.rounded(Design.outlineStrong(a), a.dp(2).toFloat()) },
            LinearLayout.LayoutParams(a.dp(36), a.dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = a.dp(10) })

        col.addView(Design.title(a, s.name, Design.T_HEADLINE).also { ViewCompat.setAccessibilityHeading(it, true) }, col.lp(22))
        s.perks.forEachIndexed { i, perk ->
            val line = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            line.addView(ImageView(a).apply { setImageDrawable(IconDrawable(a, Icon.CHECK, Design.pinkText(a), 20)) },
                LinearLayout.LayoutParams(a.dp(20), a.dp(20)).apply { marginEnd = a.dp(10) })
            line.addView(TextView(a).apply {
                text = perk; textSize = Design.T_BODY; setTextColor(Design.text(a))
            }, LinearLayout.LayoutParams(0, WRAP, 1f))
            col.addView(line, col.lp(if (i == 0) 12 else 8))
        }

        // The sum: Wingman's price, Google Play's fee if there is one, then the total they pay.
        val sum = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            background = Design.rounded(Design.tint(a), a.dp(Design.radius(20)).toFloat())
            setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(16))
        }
        sum.addView(amountRow(a, s.name, s.price + per, strong = false), sum.lp(0))
        if (s.fee != null) sum.addView(amountRow(a, "Google Play fee", "+${s.fee}", strong = false), sum.lp(10))
        sum.addView(View(a).apply { setBackgroundColor(Design.outlineStrong(a)) },
            LinearLayout.LayoutParams(MATCH, a.dp(1)).apply { topMargin = a.dp(14) })
        sum.addView(amountRow(a, "Total", s.total + per, strong = true), sum.lp(14))
        col.addView(sum, col.lp(22))

        col.addView(Design.body(
            a,
            if (s.monthly) "Renews automatically every month until you cancel. You can cancel anytime from this screen."
            else "One time, 7 days, doesn't renew.",
            Design.T_SMALL
        ).apply { setTextColor(Design.text(a)); setLineSpacing(0f, 1.3f) }, col.lp(16))

        col.addView(Design.primaryButton(a, "Confirm and pay ${s.total}") { dialog.dismiss(); onConfirm() }, col.lp(20))
        if (s.payNote != null) col.addView(
            Design.body(a, s.payNote, Design.T_SMALL).apply { gravity = Gravity.CENTER_HORIZONTAL }, col.lp(10)
        )
        col.addView(Design.ghostButton(a, "Cancel") { dialog.dismiss() }, col.lp(4))

        dialog.setContentView(NestedScrollView(a).apply {
            isVerticalScrollBarEnabled = false
            addView(col, ViewGroup.LayoutParams(MATCH, WRAP))
        })
        // Wingman's own surface with a rounded top, drawn on the sheet itself so the colour runs behind the gesture bar.
        // (Set again once shown: Material puts its own shape there when the sheet is first laid out.)
        val r = a.dp(Design.radius(28)).toFloat()
        val surface = GradientDrawable().apply {
            setColor(Design.surface(a)); cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
        val sheet = dialog.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        sheet?.background = surface
        sheet?.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ -> if (v.background !== surface) v.background = surface }
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.show()
    }

    private fun amountRow(a: AppCompatActivity, label: String, amount: String, strong: Boolean) = LinearLayout(a).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        val size = if (strong) Design.T_TITLE else Design.T_BODY
        addView(TextView(a).apply {
            text = label; textSize = size; setTextColor(Design.text(a))
            if (strong) typeface = Design.font(600)
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        addView(TextView(a).apply {
            text = amount; textSize = size; setTextColor(Design.text(a))
            typeface = Design.font(if (strong) 600 else 500); fontFeatureSettings = "tnum"; gravity = Gravity.END
        }, LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = a.dp(12) })
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
}
