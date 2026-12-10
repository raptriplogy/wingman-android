package com.wingman.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wingman.app.core.AiException
import com.wingman.app.core.Prefs
import com.wingman.app.core.Voxtale
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * Invite friends, earn replies (the server's referrals.py decides everything; this page shows it). Top to bottom: the offer,
 * progress along the ladder (1, 3, 5, 10 friends), sharing (WhatsApp first), the code, the friends so far, a box for a
 * friend's code in the first week, and the rules. Opened from Home, the Recharge screen, the out-of-replies card and the
 * keyboard. Friends are shown by the first letters of their email only.
 */
class RewardsActivity : AppCompatActivity() {

    private lateinit var col: LinearLayout
    private lateinit var body: LinearLayout
    private var page: JSONObject? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        col = column()
        setScrollContent(col, back = true)
        col.h1("Doston ko bulao, replies kamao")
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(body, col.lp(0))
        body.body("Loading…")
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        lifecycleScope.launch {
            val p = try { Voxtale.referral() } catch (e: AiException) {
                body.removeAllViews()
                body.body(e.message ?: "Couldn't load your rewards. Check your internet.")
                body.button("Try again") { load() }
                return@launch
            }
            page = p
            render(p)
            val n = p.optInt("rewarded")
            if (n > Prefs.rewardsSeen) celebrate(n, p)
            Prefs.rewardsSeen = n
        }
    }

    private fun render(p: JSONObject) {
        body.removeAllViews()
        val reward = p.optInt("reward", 25)
        val friendGets = p.optInt("friend_reward", 20)
        val cap = p.optInt("cap", 10)
        val rewarded = p.optInt("rewarded")
        val picks = p.optInt("picks", 3)
        body.body("Every friend who starts using Wingman gets you $reward free replies. They get $friendGets extra when they join with your link.")

        // ---- progress along the ladder
        val prog = body.card(20)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
        head.addView(Design.title(this, "$rewarded", 40f).apply { fontFeatureSettings = "tnum"; includeFontPadding = false })
        head.addView(Design.body(this, if (rewarded == 1) " friend joined" else " friends joined", Design.T_BODY).apply {
            setPadding(0, 0, 0, dp(4))
        })
        prog.addView(head, prog.lp())
        val ladder = p.optJSONArray("ladder")
        val steps = (0 until (ladder?.length() ?: 0)).map { ladder!!.getJSONObject(it).optInt("friends") }
        prog.addView(LadderView(this, listOf(1) + steps, rewarded.coerceAtMost(cap), cap),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)).apply { topMargin = dp(16) })
        val next = p.optJSONObject("next")
        val earned = p.optInt("earned")
        prog.addView(Design.body(this, when {
            next != null && rewarded == 0 -> "Invite ${next.optInt("more")} friends for $reward each, plus a ${next.optInt("bonus")} reply bonus at ${next.optInt("friends")}."
            next != null -> "${next.optInt("more")} more for a ${next.optInt("bonus")} reply bonus. You've earned $earned replies so far."
            else -> "You've reached $cap friends and earned $earned replies. Thank you for sharing Wingman!"
        }, Design.T_SMALL), prog.lp(8))

        // ---- share
        val link = p.optString("link")
        val code = p.optString("code")
        body.addView(Design.primaryButton(this, "Share on WhatsApp") { share(link, code, whatsapp = true) }, body.lp(20))
        val two = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        two.addView(Design.tonalButton(this, "Copy link") {
            getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Wingman", message(link, code)))
            toast("Copied. Paste it to a friend.")
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        two.addView(Design.tonalButton(this, "More apps") { share(link, code, whatsapp = false) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        body.addView(two, body.lp(12))
        body.addView(Design.body(this, "Your code: $code", Design.T_SMALL).apply {
            gravity = Gravity.CENTER; setTextIsSelectable(true)
        }, body.lp(12))

        // ---- friends so far
        val friends = p.optJSONArray("friends")
        if (friends != null && friends.length() > 0) {
            body.section("Your friends")
            val g = body.group(12)
            for (i in 0 until friends.length()) {
                val f = friends.getJSONObject(i)
                val (line, value) = when (f.optString("status")) {
                    "rewarded" -> "Using Wingman" to "+$reward"
                    "capped" -> "Joined after your first $cap" to null
                    else -> {
                        val k = f.optInt("picks")
                        (if (k >= picks && !f.optBoolean("other_day")) "Used $k of $picks replies, needs one more day"
                         else "Joined, used $k of $picks replies") to "Waiting"
                    }
                }
                g.row(f.optString("name"), line, value, chevron = false)
            }
        }

        // ---- a friend's code (first week only)
        if (p.optBoolean("can_claim")) {
            body.section("Got a code from a friend?")
            val box = body.card(12)
            val input = input("", "Their code, like ABC234").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            }
            box.addView(input, box.lp())
            box.addView(Design.tonalButton(this, "Add code") { claim(input.text.toString()) }, box.lp(12))
            box.addView(Design.body(this, "You get $friendGets free replies. Works in your first ${p.optInt("claim_days", 7)} days.", Design.T_SMALL), box.lp(8))
        }

        // ---- the rules
        body.section("How it works")
        body.note("A friend counts once they've used $picks replies on two different days, on a phone that hasn't had Wingman before.")
        body.note("You can earn for up to $cap friends, at most ${p.optInt("day_cap", 3)} a day. Rewards are free replies, never cash.")
        body.note("Friends earn you replies for using Wingman, not for ratings or reviews.")
        body.addView(View(this), LinearLayout.LayoutParams(1, dp(24)))
    }

    private fun message(link: String, code: String) =
        "Yaar, yeh try kar. Wingman kisi bhi chat mein reply likh deta hai, Hindi, English ya Hinglish mein. " +
        "Mere link se install kar, ${page?.optInt("friend_reward", 20) ?: 20} extra free replies milenge: $link (code $code)"

    private fun share(link: String, code: String, whatsapp: Boolean) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message(link, code))
        if (whatsapp) {
            for (pkg in listOf("com.whatsapp", "com.whatsapp.w4b")) {
                if (runCatching { startActivity(Intent(send).setPackage(pkg)); true }.getOrDefault(false)) return
            }
        }
        startActivity(Intent.createChooser(send, "Share Wingman"))
    }

    private fun claim(code: String) {
        if (code.isBlank()) return
        lifecycleScope.launch {
            try {
                toast(Voxtale.claimCode(code))
                load()
            } catch (e: AiException) {
                toast(e.message ?: "Couldn't add that code.")
            }
        }
    }

    private fun celebrate(n: Int, p: JSONObject) {
        val ladder = p.optJSONArray("ladder")
        val bonus = (0 until (ladder?.length() ?: 0)).map { ladder!!.getJSONObject(it) }.firstOrNull { it.optInt("friends") == n }
            ?.optInt("bonus")
        val reward = p.optInt("reward", 25)
        GiftCelebration.celebrate(this, if (bonus != null) "$n friends!" else "A friend joined",
            if (bonus != null) "+${reward + bonus} replies are yours" else "+$reward replies are yours",
            if (bonus != null) "Your friends are using Wingman, so here's $reward for the latest one and a $bonus reply bonus."
            else "Your friend is using Wingman, so $reward free replies just joined your balance.",
            button = "Keep sharing")
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_LONG).show()

    /** The ladder: a marigold bar from 0 to [cap] friends with a dot at each milestone ([steps]), filled up to [done]. */
    private class LadderView(ctx: Context, val steps: List<Int>, val done: Int, val cap: Int) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER; textSize = 13f * ctx.resources.displayMetrics.scaledDensity
            typeface = Design.font(600)
        }
        private val d = ctx.resources.displayMetrics.density

        init {
            contentDescription = "$done of $cap friends. Milestones at ${steps.joinToString(", ")} friends."
        }

        override fun onDraw(c: Canvas) {
            val pad = 14 * d
            val y = 12 * d
            val w = width - 2 * pad
            fun x(n: Int) = pad + w * n / cap
            paint.color = Design.tint(context)
            c.drawRoundRect(RectF(pad, y - 4 * d, pad + w, y + 4 * d), 4 * d, 4 * d, paint)
            if (done > 0) {
                paint.color = Design.AMBER
                c.drawRoundRect(RectF(pad, y - 4 * d, x(done), y + 4 * d), 4 * d, 4 * d, paint)
            }
            steps.forEach { n ->
                val reached = done >= n
                paint.color = if (reached) Design.AMBER else Design.surface(context)
                c.drawCircle(x(n), y, 9 * d, paint)
                paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * d
                paint.color = if (reached) Design.AMBER else Design.outlineStrong(context)
                c.drawCircle(x(n), y, 9 * d, paint)
                paint.style = Paint.Style.FILL
                text.color = if (reached) Design.text(context) else Design.textDim(context)
                c.drawText("$n", x(n), y + 30 * d, text)
            }
        }
    }
}
