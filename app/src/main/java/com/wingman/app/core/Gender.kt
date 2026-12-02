package com.wingman.app.core

/**
 * The user's grammatical gender, for languages whose verbs change with it (Hindi, Urdu, Punjabi and Hinglish: "kar rahi
 * hu" or "kar raha hu", "aaungi" or "aaunga"). Without it the model guesses, and a woman's replies come out as "main aa
 * raha hu". Set in Settings > I write as; on "auto" it is read from the user's own messages (the WhatsApp export and
 * what they sent on this phone), and stays unknown until those show it clearly.
 */
object Gender {
    const val AUTO = "auto"
    const val WOMAN = "f"
    const val MAN = "m"
    const val NEUTRAL = "x"

    // the same verbs in the same order, so one can be swapped for the other (fix)
    private val fWords = listOf("rahi", "rhi", "sakti", "skti", "chahti", "gayi", "gai", "aayi", "ayi", "thaki", "karti", "krti", "jaati",
        "jati", "rehti", "leti", "deti", "sochti", "samajhti", "padhti", "baithi", "khadi", "pahunchi", "nikli", "soyi", "uthi", "aari")
    private val mWords = listOf("raha", "rha", "sakta", "skta", "chahta", "gaya", "gya", "aaya", "aya", "thaka", "karta", "krta", "jaata",
        "jata", "rehta", "leta", "deta", "sochta", "samajhta", "padhta", "baitha", "khada", "pahuncha", "nikla", "soya", "utha", "aara")
    private val F = fWords.joinToString("|", "(?:", ")")
    private val M = mWords.joinToString("|", "(?:", ")")
    private const val HU = "(?:hu|hoon|hun|hoo|hu+n?)"
    private const val STEM = "(?:kar|kr|ja|jaa|aa|a|d|l|bol|bata|bta|dekh|so|kha|mil|bhej|rah|reh|padh|soch|chal|pahunch|nikal|bana|samjha|sun|likh|ruk|nahaa?)"
    private val opt = setOf(RegexOption.IGNORE_CASE)

    // "karungi", "aa jaungi", "karugi"; "kar rahi hu", "thak gayi hoon"; "main gayi thi"
    private val fem = listOf(
        Regex("""\b$STEM(?:u|oo)n?g(?:i|ee)\b""", opt),
        Regex("""\b$F\s+$HU\b""", opt),
        Regex("""\b(?:main|mai|mein)\b[^.?!\n]{0,24}\b$F\s+thi\b""", opt),
        Regex("""(?:ूँगी|ूंगी|ऊँगी|ऊंगी)|(?:रही|सकती|चाहती|गई|गयी|थकी|करती)\s*(?:हूँ|हूं|हू)""")
    )
    private val masc = listOf(
        Regex("""\b$STEM(?:u|oo)n?g(?:a|aa)\b""", opt),
        Regex("""\b$M\s+$HU\b""", opt),
        Regex("""\b(?:main|mai|mein)\b[^.?!\n]{0,24}\b$M\s+tha\b""", opt),
        Regex("""(?:ूँगा|ूंगा|ऊँगा|ऊंगा)|(?:रहा|सकता|चाहता|गया|थका|करता)\s*(?:हूँ|हूं|हू)""")
    )

    /** WOMAN or MAN when the user's own [messages] clearly show it (3 or more first-person forms, 80% one way), else null. */
    fun guess(messages: List<String>): String? {
        var f = 0; var m = 0
        for (t in messages) {
            f += fem.sumOf { it.findAll(t).count() }
            m += masc.sumOf { it.findAll(t).count() }
        }
        val n = f + m
        return when {
            n < 3 -> null
            f >= n * 0.8 -> WOMAN
            m >= n * 0.8 -> MAN
            else -> null
        }
    }

    /**
     * A safety net for small models that copy the other person ("aa sakta hai?" gets "haan aa jaunga" for a woman): the
     * user's own first-person verbs are switched to [g] ("aa jaunga" > "aa jaungi", "kar raha hu" > "kar rahi hu", "main
     * gaya tha" > "main gayi thi"). Only forms that can only be the speaker's own; "wo aa raha hai" is left alone.
     */
    fun fix(text: String, g: String?): String {
        if (g != WOMAN && g != MAN) return text
        val toF = g == WOMAN
        val from = if (toF) mWords else fWords
        val to = if (toF) fWords else mWords
        fun swap(w: String): String {
            val i = from.indexOfFirst { it.equals(w, true) }
            if (i < 0) return w
            val r = to[i]
            return if (w[0].isUpperCase()) r.replaceFirstChar { it.uppercase() } else r
        }
        val ending = if (toF) "(?:a|aa)" else "(?:i|ee)"
        val fromWord = if (toF) M else F
        var t = text
        t = Regex("""\b($STEM(?:u|oo)n?g)$ending\b""", opt).replace(t) { it.groupValues[1] + if (toF) "i" else "a" }
        t = Regex("""\b($fromWord)(\s+$HU)\b""", opt).replace(t) { swap(it.groupValues[1]) + it.groupValues[2] }
        t = Regex("""\b((?:main|mai|mein)\b[^.?!\n]{0,24}\b)($fromWord)(\s+)(?:${if (toF) "tha" else "thi"})\b""", opt)
            .replace(t) { it.groupValues[1] + swap(it.groupValues[2]) + it.groupValues[3] + if (toF) "thi" else "tha" }
        val dev = if (toF) listOf("ूँगा" to "ूँगी", "ूंगा" to "ूंगी", "ऊँगा" to "ऊँगी", "ऊंगा" to "ऊंगी")
                  else listOf("ूँगी" to "ूँगा", "ूंगी" to "ूंगा", "ऊँगी" to "ऊँगा", "ऊंगी" to "ऊंगा")
        dev.forEach { (a, b) -> t = t.replace(a, b) }
        val dWords = listOf("रही" to "रहा", "सकती" to "सकता", "चाहती" to "चाहता", "गयी" to "गया", "गई" to "गया", "थकी" to "थका", "करती" to "करता")
        t = Regex("""(${dWords.joinToString("|") { if (toF) it.second else it.first }})(\s*(?:हूँ|हूं|हू))""").replace(t) { m ->
            val w = m.groupValues[1]
            (if (toF) dWords.first { it.second == w }.first else dWords.first { it.first == w }.second) + m.groupValues[2]
        }
        return t
    }

    /** The reminder at the end of the request, when the user's gender is known: small models read the end best. */
    fun note(g: String?): String = when (g) {
        WOMAN -> "The user is a woman: her own lines use feminine forms (\"aa jaungi\", \"kar rahi hu\"), even where the other person spoke to her as a man (\"aa sakta hai?\", \"tu aayega\"). Just answer in her forms: never point out or joke about how they addressed her, and never say she is a woman."
        MAN -> "The user is a man: his own lines use masculine forms (\"aa jaunga\", \"kar raha hu\"), even where the other person spoke to him as a woman. Just answer in his forms: never point out how they addressed him, and never say he is a man."
        else -> ""
    }

    /** What replies use: the user's choice, or on auto what their messages show (null = not known). */
    fun current(): String? = when (val g = Prefs.myGender) {
        WOMAN, MAN, NEUTRAL -> g
        else -> guess(Prefs.styleSamples + Memory.sentTexts())
    }

    /** The prompt rule. Always present: even with the user unknown, the other person's gender must not be guessed. */
    fun rule(g: String? = current()): String {
        val me = when (g) {
            WOMAN -> "The user is a woman. Whenever the user speaks about herself, use feminine forms: \"kar rahi hu\", \"aa jaungi\", \"thak gayi\", \"main ready thi\", \"main kar sakti hu\". Never \"raha\", \"karunga\", \"gaya\" for the user."
            MAN -> "The user is a man. Whenever the user speaks about himself, use masculine forms: \"kar raha hu\", \"aa jaunga\", \"thak gaya\", \"main ready tha\", \"main kar sakta hu\". Never \"rahi\", \"karungi\", \"gayi\" for the user."
            NEUTRAL -> "The user prefers not to show a gender. Word the user's own lines so no gendered verb is needed: \"mujhse ho jayega\", \"mera ho gaya\", \"kal pakka\", \"bas 10 min\"."
            else -> "The user's gender isn't set. Work it out from the user's own \"Me:\" lines and the style examples: \"rahi hu\", \"karungi\", \"gayi thi\" mean a woman, \"raha hu\", \"karunga\", \"gaya tha\" a man. If they don't show it, word the user's lines so no gendered verb is needed (\"mujhse ho jayega\", \"mera ho gaya\", \"bas 10 min\")."
        }
        return """GENDER (Hindi, Urdu, Punjabi, Marathi, Gujarati and Hinglish verbs and adjectives change with it).
- $me Only the verb forms show it: never say it in words ("main ladki hoon", "as a guy").
- The other person: tell their gender only from their own messages ("main aa rahi hu" = a woman, "aa raha hu" = a man) or how the user already speaks to them in the chat. Never guess it from their name (Riya, Rahul), the app or the topic. If it isn't clear, use forms that don't show it for them ("kaha ho?", "kaisa raha?", "tum aa jao") and no "bhai", "bro", "didi" or "behen" unless the chat already uses it."""
    }
}
