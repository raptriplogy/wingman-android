package com.wingman.app.core

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray

/** All user settings. Every value is editable in the app, nothing is hard-wired. */
object Prefs {
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) {
            sp = ctx.applicationContext.getSharedPreferences("wingman", Context.MODE_PRIVATE)
        }
    }

    private fun s(k: String, d: String) = sp.getString(k, d) ?: d
    private fun ps(k: String, v: String) = sp.edit().putString(k, v).apply()
    private fun b(k: String, d: Boolean) = sp.getBoolean(k, d)
    private fun pb(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()
    private fun i(k: String, d: Int) = sp.getInt(k, d)
    private fun pi(k: String, v: Int) = sp.edit().putInt(k, v).apply()

    // ---- Voxtale account (Wingman's AI runs on the Voxtale server) ----
    var voxtaleSession: String get() = s("voxtaleSession", ""); set(v) = ps("voxtaleSession", v.trim())
    var voxtaleEmail: String get() = s("voxtaleEmail", ""); set(v) = ps("voxtaleEmail", v.trim())
    /** This phone's Android ID (set at app start); the server keeps only a scrambled copy, to count guest replies per phone. */
    var deviceId: String get() = s("deviceId", ""); set(v) = ps("deviceId", v.trim())
    /** Guest pass for replies before signing in (POST /wingman/guest). */
    var wingmanGuest: String get() = s("wingmanGuest", ""); set(v) = ps("wingmanGuest", v.trim())
    // ---- What this phone may do, from GET /wingman/me (the server decides; this is only the last answer) ----
    var planName: String get() = s("planName", ""); set(v) = ps("planName", v)
    var planLeft: Int get() = i("planLeft", -1); set(v) = pi("planLeft", v)
    var planLimit: Int get() = i("planLimit", 0); set(v) = pi("planLimit", v)
    var planAway: Boolean get() = b("planAway", false); set(v) = pb("planAway", v)
    /** Replies a new account gets on signing in (the server's welcome replies); 0 until the server has said. */
    var welcomeReplies: Int get() = i("welcomeReplies", 0); set(v) = pi("welcomeReplies", v)
    /** Home's "Not now" on the read-the-chat step: hidden until then. */
    var assistLaterUntil: Long get() = sp.getLong("assistLaterUntil", 0L); set(v) = sp.edit().putLong("assistLaterUntil", v).apply()
    var planProUntil: Long get() = sp.getLong("planProUntil", 0L); set(v) = sp.edit().putLong("planProUntil", v).apply()
    // ---- the recharge balance (/wingman/me): replies bought, today's free ones, auto-recharge, the 18+ answer
    var balance: Int get() = i("balance", 0); set(v) = pi("balance", v)
    var freeLeft: Int get() = i("freeLeft", 0); set(v) = pi("freeLeft", v)
    var freeDaily: Int get() = i("freeDaily", 0); set(v) = pi("freeDaily", v)
    var paidEver: Boolean get() = b("paidEver", false); set(v) = pb("paidEver", v)
    /** /me's "auto" object as JSON: enabled, status (off, setting_up, active, pending, paused, failed), pack, threshold. */
    var autoJson: String get() = s("autoJson", "{}"); set(v) = ps("autoJson", v)
    /** /me's "packs" list as JSON (id, replies, amount, label, name, popular, play_product); "" until the first /me. */
    var packsJson: String get() = s("packsJson", ""); set(v) = ps("packsJson", v)
    /** When this phone answered "Yes, I'm 18 or older" (onboarding); 0 = not asked yet. */
    var ageConfirmedAt: Long get() = sp.getLong("ageConfirmedAt", 0L); set(v) = sp.edit().putLong("ageConfirmedAt", v).apply()
    fun auto(): org.json.JSONObject = runCatching { org.json.JSONObject(autoJson) }.getOrDefault(org.json.JSONObject())
    /** Who bills the plan ("play" or "razorpay", "" for none), its state (active, canceling, past_due…), whether the one
     *  Week Pass was used, and the scrambled account tag Google Play purchases carry. */
    var subSource: String get() = s("subSource", ""); set(v) = ps("subSource", v)
    var subStatus: String get() = s("subStatus", ""); set(v) = ps("subStatus", v)
    var weekUsed: Boolean get() = b("weekUsed", false); set(v) = pb("weekUsed", v)

    var billingTag: String get() = s("billingTag", ""); set(v) = ps("billingTag", v)
    /** Max given free to testers (the plan says "max", it ends at planProUntil and never renews). */
    var planGift: Boolean get() = b("planGift", false); set(v) = pb("planGift", v)
    /** Why the plan is free: "tester" (the alpha testers' month) or "launch" (the launch offer for new sign-ups). */
    var giftReason: String get() = s("giftReason", ""); set(v) = ps("giftReason", v)
    /** "Max (free for testers)" or "Max (launch gift)", for wherever the plan's name is shown. */
    fun giftPlanLabel() = "Max (" + (if (giftReason == "tester") "free for testers" else "launch gift") + ")"
    /** The end of the last gift the celebration was shown for (GiftCelebration), so each gift shows once. */
    var giftCelebrated: Long get() = sp.getLong("giftCelebrated", 0L); set(v) = sp.edit().putLong("giftCelebrated", v).apply()
    // ---- invite friends (core/Referral, ui/RewardsActivity)
    /** The server has the Rewards page (/wingman/me "referrals"); off on older servers, so nothing shows. */
    var rewardsOn: Boolean get() = b("rewardsOn", false); set(v) = pb("rewardsOn", v)
    /** The server has Ask Wingman (/wingman/me "chat"); off on older servers, so its tab doesn't show. */
    var chatOn: Boolean get() = b("chatOn", false); set(v) = pb("chatOn", v)
    /** The server can look at screenshots in Ask Wingman (/wingman/me "chat_pictures"); an older one would ignore them and still charge. */
    var chatPicturesOn: Boolean get() = b("chatPicturesOn", false); set(v) = pb("chatPicturesOn", v)
    /** Replies an answer about screenshots uses (/wingman/me "chat_picture_cost"); one without uses 1. */
    var chatPictureCost: Int get() = i("chatPictureCost", 1); set(v) = pi("chatPictureCost", v)
    /** The friend's code this phone was installed with (Google Play's install referrer), until it is sent after sign-in. */
    var refCode: String get() = s("refCode", ""); set(v) = ps("refCode", v.trim())
    /** The install referrer has been read (it is read once). */
    var refRead: Boolean get() = b("refRead", false); set(v) = pb("refRead", v)
    /** Friends rewarded when the Rewards page last showed: more now means confetti. */
    var rewardsSeen: Int get() = i("rewardsSeen", 0); set(v) = pi("rewardsSeen", v)
    /** The "invite friends" nudge: picks counted, when it last showed, and "no thanks" taps (two stop it for good). */
    var nudgePicks: Int get() = i("nudgePicks", 0); set(v) = pi("nudgePicks", v)
    var nudgeAt: Long get() = sp.getLong("nudgeAt", 0L); set(v) = sp.edit().putLong("nudgeAt", v).apply()
    var nudgeNo: Int get() = i("nudgeNo", 0); set(v) = pi("nudgeNo", v)
    /** Away mode: open to every signed-in account, as the server last said. */
    fun awayAllowed() = planAway

    // ---- Required update (from /wingman/me, /wingman/latest, or a 426 on /wingman/complete) ----
    /** The server said this build is too old. It counts only for the build that heard it, and only while this build is
     *  below the server's floor, so it clears by itself once the new version runs. */
    val updateRequired: Boolean
        get() {
            val code = com.wingman.app.BuildConfig.VERSION_CODE
            if (i("updateRequiredAt", 0) != code) return false
            val min = i("updateMinCode", 0)
            return min == 0 || code < min
        }
    /** What the server last said; true the first time it becomes required (for the analytics event). */
    fun setUpdateRequired(required: Boolean, minCode: Int = 0): Boolean {
        val was = updateRequired
        if (required) sp.edit().putInt("updateRequiredAt", com.wingman.app.BuildConfig.VERSION_CODE)
            .apply { if (minCode > 0) putInt("updateMinCode", minCode) }.apply()
        else sp.edit().remove("updateRequiredAt").remove("updateMinCode").apply()
        return required && !was
    }

    // ---- Reply style ----
    var language: String get() = s("language", "auto"); set(v) = ps("language", v)
    var defaultTone: String get() = s("defaultTone", Tones.ALL.first()); set(v) = ps("defaultTone", v)
    /** Always 3: every reply set costs one AI call, and more replies per call only cost more (no setting for it). */
    val replyCount: Int get() = 3
    var aboutMe: String get() = s("aboutMe", ""); set(v) = ps("aboutMe", v)

    // ---- Background (Home's "Keep Wingman working" card) ----
    /** Xiaomi: the person opened Xiaomi's own settings or the Autostart list (key kept from older builds). Android can't
     *  report Autostart, so on Xiaomi this stands in for it. */
    var xiaomiSetupSeen: Boolean get() = b("step3Seen", false); set(v) = pb("step3Seen", v)
    /** Xiaomi: "I've done this" on the card, which then stays away even if Android still says battery limits are on. */
    var backgroundCardDone: Boolean get() = b("backgroundCardDone", false); set(v) = pb("backgroundCardDone", v)

    // ---- Bubble ----
    var bubbleEnabled: Boolean get() = b("bubbleEnabled", true); set(v) = pb("bubbleEnabled", v)
    var bubbleAutoRun: Boolean get() = b("bubbleAutoRun", true); set(v) = pb("bubbleAutoRun", v)
    /** Where the bubble rests: on the right edge or the left, and how far down the screen (0 = top, 1 = bottom). Kept
     *  as an edge and a fraction, so it lands in the same place after a rotation or on a phone with another size. */
    var bubbleRight: Boolean get() = b("bubbleRight", true); set(v) = pb("bubbleRight", v)
    var bubbleYFraction: Float
        get() = sp.getFloat("bubbleYFraction", BUBBLE_Y_DEFAULT)
        set(v) = sp.edit().putFloat("bubbleYFraction", v.coerceIn(0f, 1f)).apply()
    /** Builds before Release A kept the bubble in pixels (bubbleX / bubbleY): turned into an edge and a fraction once. */
    fun migrateBubblePosition(screenW: Int, screenH: Int, size: Int) {
        val x = i("bubbleX", -1); val y = i("bubbleY", -1)
        if (x < 0 && y < 0) return
        val e = sp.edit().remove("bubbleX").remove("bubbleY")
        if (x >= 0 && screenW > 0) e.putBoolean("bubbleRight", x + size / 2 >= screenW / 2)
        if (y >= 0 && screenH > 0) e.putFloat("bubbleYFraction", (y.toFloat() / screenH).coerceIn(0f, 1f))
        e.apply()
    }
    fun resetBubblePosition() = sp.edit().remove("bubbleRight").remove("bubbleYFraction").apply()
    const val BUBBLE_Y_DEFAULT = 0.38f

    /** "Hide for 1 hour": the bubble stays away until this time (epoch ms; 0 = not snoozed). */
    var bubbleSnoozeUntil: Long get() = sp.getLong("bubbleSnoozeUntil", 0L); set(v) = sp.edit().putLong("bubbleSnoozeUntil", v).apply()
    /** "Hide in <app>": apps where the bubble stays away until it is shown again. */
    var bubbleHiddenApps: Set<String>
        get() = sp.getStringSet("bubbleHiddenApps", emptySet())?.toSet() ?: emptySet()
        set(v) = sp.edit().putStringSet("bubbleHiddenApps", v).apply()
    fun bubbleSnoozed() = bubbleSnoozeUntil > System.currentTimeMillis()
    /** May the bubble show over [pkg]? The Settings switch, the 1-hour snooze and the per-app hiding together. */
    fun bubbleShouldShow(pkg: String?): Boolean = bubbleEnabled && !bubbleSnoozed() && (pkg == null || pkg !in bubbleHiddenApps)
    /** Hidden for any reason the bubble itself offers (switched off, snoozed, or hidden in some apps). */
    fun bubbleHiddenAnyhow() = !bubbleEnabled || bubbleSnoozed() || bubbleHiddenApps.isNotEmpty()

    var minTextLines: Int get() = i("minTextLines", 2); set(v) = pi("minTextLines", v.coerceIn(1, 10))

    // ---- Learn my style ----
    var myName: String get() = s("myName", ""); set(v) = ps("myName", v.trim())
    /** Settings > I write as: Gender.AUTO (read from the user's own messages), WOMAN, MAN or NEUTRAL. */
    var myGender: String get() = s("myGender", Gender.AUTO); set(v) = ps("myGender", v)
    var styleProfile: String get() = s("styleProfile", ""); set(v) = ps("styleProfile", v.trim())
    var styleEnabled: Boolean get() = b("styleEnabled", true); set(v) = pb("styleEnabled", v)
    /** "Learn from my use": Wingman keeps what you send and which replies you pick, on this phone only (core/Memory). */
    var learnOn: Boolean get() = b("learnOn", true); set(v) = pb("learnOn", v)
    var styleSamples: List<String>
        get() {
            val arr = JSONArray(s("styleSamples", "[]"))
            return List(arr.length()) { arr.getString(it) }
        }
        set(v) = ps("styleSamples", JSONArray(v.takeLast(400)).toString())

    // ---- Away mode ----
    /** "chat" = keep the conversation going as you; "busy" = polite "I'm busy" replies. */
    var awayMode: String get() = s("awayMode", "chat"); set(v) = ps("awayMode", v)
    /** 0 = safe, 1 = confident, 2 = bold. Used by the bubble and by auto-reply. */
    var boldness: Int get() = i("boldness", 2); set(v) = pi("boldness", v.coerceIn(0, 2))
    /** In chat mode: max replies to one chat per hour (keeps a runaway bot-to-bot loop in check). */
    var chatMaxPerChatHour: Int get() = i("chatMaxPerChatHour", 40); set(v) = pi("chatMaxPerChatHour", v.coerceIn(1, 500))
    fun pausedUntil(conv: String): Long = sp.getLong("paused|$conv", 0L)
    fun pauseChat(conv: String, untilMs: Long) = sp.edit().putLong("paused|$conv", untilMs).apply()
    fun chatReplyTimes(conv: String): MutableList<Long> {
        val arr = JSONArray(s("chatTimes|$conv", "[]"))
        val cutoff = System.currentTimeMillis() - 3_600_000L
        return MutableList(arr.length()) { arr.getLong(it) }.filter { it > cutoff }.toMutableList()
    }
    fun recordChatReply(conv: String, t: Long) {
        val l = chatReplyTimes(conv); l.add(t); ps("chatTimes|$conv", JSONArray(l).toString())
    }

    var awayEnabled: Boolean get() = b("awayEnabled", false); set(v) = pb("awayEnabled", v)
    var awayContext: String get() = s("awayContext", ""); set(v) = ps("awayContext", v)
    var awayApps: Set<String>
        get() {
            if (!sp.getBoolean("smsAddedV1", false)) {
                val cur = sp.getStringSet("awayApps", null)?.toSet()
                if (cur != null) sp.edit().putStringSet("awayApps", cur + KnownApps.SMS_APPS).apply()
                sp.edit().putBoolean("smsAddedV1", true).apply()
            }
            return sp.getStringSet("awayApps", KnownApps.AWAY_DEFAULT)?.toSet() ?: KnownApps.AWAY_DEFAULT
        }
        set(v) = sp.edit().putStringSet("awayApps", v).apply()
    var awayGroups: Boolean get() = b("awayGroups", false); set(v) = pb("awayGroups", v)
    var awayDelaySec: Int get() = i("awayDelaySec", 8); set(v) = pi("awayDelaySec", v.coerceIn(0, 600))
    var awayCooldownMin: Int get() = i("awayCooldownMin", 30); set(v) = pi("awayCooldownMin", v.coerceIn(0, 1440))
    var awayMaxPerHour: Int get() = i("awayMaxPerHour", 20); set(v) = pi("awayMaxPerHour", v.coerceIn(1, 500))
    // The tag after an auto-reply ("(auto-reply)"): off and empty until someone chooses one
    var awayTagOn: Boolean get() = b("awayTagOn", false); set(v) = pb("awayTagOn", v)
    var awayTag: String get() = s("awayTag", "").let { if (it.trim() == "— auto-reply") "(auto-reply)" else it }; set(v) = ps("awayTag", v)
    /** Type the picked reply into the message box letter by letter, like a person, instead of pasting it at once. */
    var typeLikeHuman: Boolean get() = b("typeLikeHuman", true); set(v) = pb("typeLikeHuman", v)
    var awayBlockList: String get() = s("awayBlock", ""); set(v) = ps("awayBlock", v)
    var awayAllowOnly: String get() = s("awayAllowOnly", ""); set(v) = ps("awayAllowOnly", v)
    /** Practice run: decide and log replies, but don't actually send them. */
    var awayTestMode: Boolean get() = b("awayTestModeV2", false); set(v) = pb("awayTestModeV2", v)
    var awayUrgentAlert: Boolean get() = b("awayUrgentAlertV2", false); set(v) = pb("awayUrgentAlertV2", v)

    /** Comma- or newline-separated names → cleaned lowercase list. */
    fun nameList(raw: String): List<String> =
        raw.split(',', '\n').map { it.trim().lowercase() }.filter { it.isNotEmpty() }

    // ---- Away-mode bookkeeping (dedupe, cooldowns, hourly cap) ----
    fun lastSeen(conv: String): Long = sp.getLong("seen|$conv", 0L)
    fun setLastSeen(conv: String, t: Long) = sp.edit().putLong("seen|$conv", t).apply()
    fun lastReplied(conv: String): Long = sp.getLong("replied|$conv", 0L)
    fun setLastReplied(conv: String, t: Long) = sp.edit().putLong("replied|$conv", t).apply()

    fun recentReplyTimes(): MutableList<Long> {
        val arr = JSONArray(s("replyTimes", "[]"))
        val cutoff = System.currentTimeMillis() - 3_600_000L
        return MutableList(arr.length()) { arr.getLong(it) }.filter { it > cutoff }.toMutableList()
    }

    fun recordReplyTime(t: Long) {
        val l = recentReplyTimes(); l.add(t); ps("replyTimes", JSONArray(l).toString())
    }

    // raw access for the log
    internal fun raw(): SharedPreferences = sp
}

object Tones {
    /** "Mix" = one of each flavour; anything else = several takes on that tone. */
    val ALL = listOf("Mix", "Smart", "Polite", "Confident", "Warm", "Funny", "Flirty", "Formal", "Short", "Say no nicely", "Apologise")

    /** The name people see for a stored tone, the same as on the reply panel's chips (the stored value stays). */
    fun label(tone: String): String = when (tone) {
        "Mix" -> "Best"
        "Warm" -> "Friendly"
        "Say no nicely" -> "Say no"
        "Apologise" -> "Sorry"
        else -> tone
    }
}

object Languages {
    /** code → label shown in settings. "auto" mirrors whatever the chat uses. */
    val ALL = listOf(
        "auto" to "Auto (match the chat)",
        "english" to "English",
        "hinglish" to "Hinglish (Hindi in English letters)",
        "hindi" to "हिन्दी Hindi",
        "bengali" to "বাংলা Bengali",
        "banglish" to "Banglish (Bengali in English letters)",
        "tanglish" to "Tanglish (Tamil in English letters)",
        "tenglish" to "Tenglish (Telugu in English letters)",
        "manglish" to "Manglish (Malayalam in English letters)",
        "kanglish" to "Kanglish (Kannada in English letters)",
        "marathi_roman" to "Marathi in English letters",
        "gujarati_roman" to "Gujarati in English letters",
        "punjabi_roman" to "Punjabi in English letters",
        "urdu_roman" to "Roman Urdu (Urdu in English letters)",
        "arabizi" to "Arabizi (Arabic in English letters)",
        "marathi" to "मराठी Marathi",
        "tamil" to "தமிழ் Tamil",
        "telugu" to "తెలుగు Telugu",
        "gujarati" to "ગુજરાતી Gujarati",
        "kannada" to "ಕನ್ನಡ Kannada",
        "malayalam" to "മലയാളം Malayalam",
        "punjabi" to "ਪੰਜਾਬੀ Punjabi",
        "urdu" to "اردو Urdu",
        "spanish" to "Español Spanish",
        "portuguese" to "Português Portuguese",
        "arabic" to "العربية Arabic",
        "indonesian" to "Bahasa Indonesia",
        "french" to "Français French",
        "vietnamese" to "Vietnamese (Tiếng Việt)",
        "korean" to "Korean (한국어)",
        "chinese" to "Chinese (中文)",
        "japanese" to "Japanese (日本語)",
        "russian" to "Russian (Русский)",
        "german" to "German (Deutsch)",
        "thai" to "Thai (ไทย)"
    )

    /** Short label for the bubble's language pill. */
    fun shortLabel(code: String) = when (code) {
        "auto" -> "Auto"; "english" -> "EN"; "hinglish" -> "Hinglish"; "banglish" -> "Banglish"
        "tanglish" -> "Tanglish"; "tenglish" -> "Tenglish"; "manglish" -> "Manglish"; "kanglish" -> "Kanglish"
        "marathi_roman" -> "Marathi (abc)"; "gujarati_roman" -> "Gujarati (abc)"; "punjabi_roman" -> "Punjabi (abc)"
        "urdu_roman" -> "Roman Urdu"; "arabizi" -> "Arabizi"
        else -> ALL.firstOrNull { it.first == code }?.second?.substringBefore(' ') ?: "Auto"
    }

    /** Languages whose script the free on-phone reader can't read → screenshots go to the vision AI. */
    private val VISION_SCRIPTS = setOf("bengali", "tamil", "telugu", "gujarati", "kannada", "malayalam", "punjabi", "urdu", "arabic", "korean", "chinese", "japanese", "russian", "thai")
    fun needsVision(code: String) = code in VISION_SCRIPTS
    fun prefersDevanagari(code: String) = code == "hindi" || code == "marathi"

    /** Does this text use a script the on-phone reader can't handle? (Bengali, Tamil, Arabic…) */
    private val visionScriptRe = Regex("[\\u0980-\\u0D7F\\u0600-\\u06FF\\u0A00-\\u0AFF]")
    private val devanagariRe = Regex("[\\u0900-\\u097F]")
    fun textNeedsVision(text: String) = visionScriptRe.findAll(text).take(5).count() >= 5
    fun textIsDevanagari(text: String) = devanagariRe.findAll(text).take(5).count() >= 5
}

object KnownApps {
    val MESSAGING = linkedMapOf(
        "com.whatsapp" to "WhatsApp",
        "com.whatsapp.w4b" to "WhatsApp Business",
        "org.telegram.messenger" to "Telegram",
        "com.instagram.android" to "Instagram",
        "com.facebook.orca" to "Messenger",
        "com.google.android.apps.messaging" to "Messages (SMS)",
        "com.android.mms" to "Messages (Xiaomi SMS)",
        "com.android.messaging" to "Messages (SMS)",
        "com.oneplus.mms" to "Messages (OnePlus SMS)",
        "com.samsung.android.messaging" to "Samsung Messages",
        "org.thoughtcrime.securesms" to "Signal",
        "com.linkedin.android" to "LinkedIn",
        "com.snapchat.android" to "Snapchat",
        "com.discord" to "Discord",
        "com.Slack" to "Slack",
        "com.microsoft.teams" to "Teams",
        "com.google.android.gm" to "Gmail",
        "com.tinder" to "Tinder",
        "com.bumble.app" to "Bumble",
        "co.hinge.app" to "Hinge"
    )
    /** Text-message (SMS) apps from different phone brands. */
    val SMS_APPS = setOf(
        "com.google.android.apps.messaging", "com.android.mms", "com.android.messaging",
        "com.samsung.android.messaging", "com.oneplus.mms"
    )
    val AWAY_DEFAULT = setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger") + SMS_APPS
    /** Apps whose notifications usually carry a working Reply action. */
    val AWAY_CHOICES = listOf(
        "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.android.mms",
        "com.google.android.apps.messaging", "com.samsung.android.messaging", "com.facebook.orca",
        "com.instagram.android", "org.thoughtcrime.securesms", "com.Slack", "com.microsoft.teams"
    )
    fun label(pkg: String?) = MESSAGING[pkg] ?: pkg ?: "app"

    /** Email apps: a reply there is an email (greeting, a few sentences, sign-off), not a text. */
    val EMAIL_APPS = setOf(
        "com.google.android.gm", "com.microsoft.office.outlook", "com.yahoo.mobile.client.android.mail",
        "ch.protonmail.android", "com.samsung.android.email.provider", "com.google.android.apps.inbox"
    )
    /** Dating apps: the only place the reply panel offers the Flirty tone. */
    val DATING_APPS = setOf(
        "com.tinder", "com.bumble.app", "co.hinge.app", "com.aisle.app", "com.trulymadly.android.app",
        "com.ftw_and_co.happn", "com.okcupid.okcupid", "com.quackquack", "com.coffeemeetsbagel"
    )
    private val DATING_LABELS = setOf("tinder", "bumble", "hinge", "aisle", "trulymadly", "happn", "okcupid", "quackquack", "coffee meets bagel")
    fun isDating(pkg: String?) = pkg in DATING_APPS
    /** The panel only has the app's name ([labelOf]); a dating app's name starts with one of these. */
    fun isDatingLabel(label: String?): Boolean {
        val l = label?.trim()?.lowercase() ?: return false
        return DATING_LABELS.any { l == it || l.startsWith("$it ") || l.startsWith("$it:") }
    }

    /** Work and professional apps: short and professional, still a message. */
    val WORK_APPS = setOf("com.linkedin.android", "com.Slack", "com.microsoft.teams", "com.google.android.apps.dynamite")

    /** The apps Wingman's accessibility service works in while "Show in every app" is off: chats, email, work and dating
     *  apps. Payment and bank apps (GPay, PhonePe, Paytm…) refuse to run beside a service that can read every app, so it
     *  is limited to these (ReplyAccessibilityService.applyScope); keep res/values/a11y_apps.xml in step for the moment
     *  before the service has started. */
    val BUBBLE_APPS: Set<String> get() = MESSAGING.keys + EMAIL_APPS + WORK_APPS + DATING_APPS

    /** "chat" (a texting app), "email", "work" (LinkedIn, Slack, Teams) or "other" (any other app with the bubble on in
     *  all apps: a store review, a comment box, a support ticket, a form). Decides how the reply is written and sent. */
    fun kindOf(pkg: String?): String = when {
        pkg == null -> "chat"
        pkg in EMAIL_APPS -> "email"
        pkg in WORK_APPS -> "work"
        pkg in MESSAGING -> "chat"
        else -> "other"
    }
    /** The app's own name for any app (Android's label), falling back to [label]. */
    fun labelOf(ctx: android.content.Context, pkg: String?): String {
        if (pkg == null) return "this app"
        MESSAGING[pkg]?.let { return it }
        return runCatching {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: pkg
    }
}
