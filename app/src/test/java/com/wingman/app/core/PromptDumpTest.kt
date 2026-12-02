package com.wingman.app.core

import android.content.SharedPreferences
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Test
import java.io.File

/** Writes out what the app sends the server for a fixed set of chats (the task and its facts per case); the server's
 *  prompts are built from these (the server's own tests compare them with the prompts the app used to build). Run with WINGMAN_PROMPT_DUMP=/path/out.jsonl set; skipped otherwise. */
class PromptDumpTest {

    class Case(val id: String, val app: String, val contact: String?, val transcript: String, val tone: String = "Mix",
               val instruction: String = "", val kind: String = "chat")

    private val cases = listOf(
        Case("1-tinder-trek", "Tinder", "Riya", "Them: just got back from a trek to triund, legs are dead lol"),
        Case("2-hinglish-movie", "WhatsApp", "Kabir", "Them: kal movie chalein? im free after 6\nMe: kaunsi\nThem: tu bata, kuch bhi chlega"),
        Case("3-bumble-mine-last", "Bumble", "Sana", "Them: haha maybe\nMe: so what do you do on weekends?"),
        Case("4-insta-dry", "Instagram", "Meera", "Me: how was your day\nThem: fine"),
        Case("5-hinge-say-no", "Hinge", "Aarav", "Them: coffee tomorrow evening?", instruction = "say no, offer Friday"),
        Case("6-whatsapp-unclear", "WhatsApp", "Mom", "Them: did you reach?\n?: yes just now\nThem: ok call me when free"),
        Case("7-playstore-review", "Play Store", null, "Wingman: AI Reply Helper\nRate this app\n[Rating chosen: 4 of 5]\nDescribe your experience (optional)", kind = "other"),
        Case("8-gmail-invoice", "Gmail", "Priya", "Hi Atul,\nCan you share the invoice for October and confirm Thursday's call?\nRegards,\nPriya", kind = "email"),
        Case("9-upset", "WhatsApp", "Neha", "Me: hey you ok?\nThem: not really. got rejected from the job i really wanted"),
        Case("10-short-tone", "Tinder", "Isha", "Them: so are you a dog person or a cat person?", tone = "Short"),
        Case("11-mummy", "WhatsApp", "Mummy", "Them: beta khana kha liya?\nMe: haan\nThem: Sunday ko ghar aa rahe ho na? papa puch rahe the"),
        Case("12-slack-colleague", "Slack", "Priya", "Them: hey, can you take a look at the deck before 4? client call moved up", kind = "work"),
        Case("13-elder-aap", "WhatsApp", "Sharma Uncle", "Them: Beta aapke papa ka phone nahi lag raha, sab theek hai na?"),

        // Mood over a whole chat: the last message alone would mislead (a warm chat that ends in "ok", a joke that hurt...)
        Case("14-warm-then-ok", "WhatsApp", "Aditi", chat(
            earlier = """Them: GUESS WHO GOT THE JOB 🎉🎉
Me: NO WAY. the design one??
Them: yesss the design one!! they called this morning, i screamed in the auto 😂
Me: the auto wala must have loved that
Them: he said "madam shaadi fix ho gayi kya" 😭😭
Me: hahaha honestly same energy
Them: you're coming to celebrate right? goa plan is ON now, no excuses
Me: obviously. i already told my boss i have a "family function"
Them: 😂😂 liar. ok i'm so happy rn, can't stop smiling""",
            screen = """Me: you deserve it, you worked so hard for this one
Them: stoppp you'll make me cry 🥹 thank you, means a lot
Me: i'll send you the hotel options in a bit, the one with the pool looks so good 😄
Them: ok""")),
        Case("15-hinglish-warm-then-hmm", "Hinge", "Tanvi", chat(
            earlier = """Them: acha toh tum woh ho jo pineapple pizza pe khaate ho 🤨
Me: guilty. aur garv se
Them: red flag itna bada ki chand se dikhe 😂
Me: tumhari profile me likha tha "open minded"
Them: pizza ke alawa sab me 😌
Me: theek hai, ek baar mere saath khao, pasand nahi aaya toh bill mera
Them: deal. par haarne ke baad rona mat 😏""",
            screen = """Me: main nahi haarta, tum ready raho
Them: hahaha dekhte hain mr confident
Me: waise aaj din kaisa tha tumhara?
Them: hmm""")),
        Case("16-playful-to-hurt", "WhatsApp", "Sneha", chat(
            earlier = """Them: aaj maine pehli baar biryani banayi 😎 photo dekho
Me: ooh looks legit! kisne sikhaya
Them: youtube university 😂 3 ghante lage
Me: 3 ghante?? itne me toh swiggy 6 baar aa jata
Them: haha shut up, taste me swiggy se better hai""",
            screen = """Me: pakka? pichli baar ki maggi yaad hai, woh bhi jal gayi thi 😂 tumse kitchen nahi hoga
Them: wow
Them: main itne mann se bana rahi thi. har baar mazak udana zaroori hai kya""")),
        Case("17-short-after-letdown", "WhatsApp", "Riddhi", chat(
            earlier = """Them: kal 8 baje pakka na? maine table book kar di hai 🥰
Me: haan pakka, 8 baje
Them: yay finally!! itne din baad mil rahe hain
Me: i know, can't wait""",
            screen = """Them: main pahunch gayi, tum kahan ho?
Them: 40 min ho gaye
Me: shit sorry, office me phas gaya tha, bhool hi gaya batana. kal chalein?
Them: ok""")),
        Case("18-work-formal-one-casual", "WhatsApp", "Mehta Sir", chat(
            earlier = """Them: Good morning. Please share the revised quotation by today evening.
Me: Good morning sir. Sure, I will send it by 5 pm.
Them: Kindly include the AMC charges separately this time.
Me: Noted sir, I will add a separate line for AMC.
Them: Thank you. Also confirm the delivery timeline in the same mail.""",
            screen = """Me: Sir, the revised quotation is sent on mail with AMC and the delivery timeline.
Them: Received. Will go through it and revert by tomorrow.
Me: Thank you sir.
Them: haha that was quick 👍 good job""")),
        Case("19-family-earlier-plan", "WhatsApp", "Mummy", chat(
            earlier = """Them: beta papa ka doctor ka appointment Saturday 11 baje ka mil gaya hai, Dr. Bansal ke paas
Me: theek hai mummy, main le jaunga papa ko
Them: unki purani reports tumhare paas hain na? woh bhi le aana
Me: haan meri almirah me hain, le aaunga
Them: aur Sunday ko mausi aa rahi hain lunch pe, ghar pe hi rehna""",
            screen = """Them: khana kha liya?
Me: haan mummy kha liya
Them: beta kal ka yaad hai na?""")),
        Case("20-running-joke", "Instagram", "Zoya", chat(
            earlier = """Them: i just walked into a glass door at the mall. in front of everyone.
Me: HAHAHA no. please tell me someone filmed it
Them: the security guard asked if i needed water 😭
Me: from now on you are officially Glass Door Zoya
Them: i hate that this will stick
Me: it's already saved in my contacts""",
            screen = """Them: ok so update
Them: today i pushed a door that said pull. for like 10 seconds 😭""")),
        Case("21-dry-throughout", "Bumble", "Kiara", """Me: hey! saw you're into trekking too, where did you go last?
Them: manali
Me: nice, i did hampta pass last year, it was unreal. did you do any of the high passes?
Them: no
Me: fair, they're a lot haha. what else do you do on weekends?
Them: nothing much
Me: a calm weekend person, respect. any show you're watching these days?
Them: k"""),

        // Gender: Hindi verbs show who speaks. The user's comes from Settings or their messages (WINGMAN_PROMPT_DUMP_GENDER),
        // the other person's only from what they wrote, never from a name.
        Case("22-assumes-male-user", "WhatsApp", "Kabir", "Them: Bhai Saturday ko flat shift kar raha hoon. Subah 7 baje aa sakta hai help karne? Bas 4-5 ghante ka kaam hai"),
        Case("23-she-arrived", "WhatsApp", "Sam", "Them: main pahunch gayi, tu kaha hai? 10 min se wait kar rahi hu"),
        Case("24-mummy-tired", "WhatsApp", "Mummy", "Them: beta aaj phone nahi kiya, bahut thak gaye ho kya? khana khaya?"),
        Case("25-name-only", "Instagram", "Riya", "Them: kal ka plan pakka? tu aayega ya phir se cancel"),
    )

    /** A transcript the way the bubble sends it: what Wingman saved from this chat, then what is on screen now. */
    private fun chat(earlier: String, screen: String) =
        "Earlier in this chat (saved by Wingman):\n$earlier\n\nOn screen right now (most recent):\n$screen"

    /** Away auto-replies ("chat" mode), where the mood of the whole chat matters the same way. */
    private val awayCases = listOf(
        Case("away-1-warm-then-short", "WhatsApp", "Aditi", """Them: GUESS WHO GOT THE JOB 🎉🎉
Me: NO WAY. the design one??
Them: yesss!! they called this morning, i screamed in the auto 😂
Me: the auto wala must have loved that
Them: he said "madam shaadi fix ho gayi kya" 😭
Me: hahaha. so where's my treat
Them: hmm lets see"""),
        Case("away-2-playful-to-hurt", "WhatsApp", "Sneha", """Them: aaj maine pehli baar biryani banayi 😎
Me: 3 ghante?? itne me toh swiggy 6 baar aa jata
Them: haha shut up, taste me swiggy se better hai
Me: pakka? pichli baar ki maggi bhi jal gayi thi 😂 tumse kitchen nahi hoga
Them: wow
Them: main itne mann se bana rahi thi. har baar mazak udana zaroori hai kya"""),
        Case("away-3-elder-formal", "WhatsApp", "Sharma Uncle", """Them: Beta namaste, aap kaise ho?
Me: Namaste uncle, main theek hoon. Aap bataiye
Them: Sab badhiya. Aapke papa ko bolna Sunday ko society meeting hai
Me: Ji uncle, bol dunga
Them: Aur beta aapki job kaisi chal rahi hai?"""),
    )

    private fun capture(answer: (String, JSONObject) -> String) = object : AiClient {
        override suspend fun complete(system: String, userText: String, imageJpegBase64: String?, maxTokens: Int,
                                      wantJson: Boolean, kind: String): String = error("prompts are built on the server now")
        override suspend fun write(task: String, facts: JSONObject, imageJpegBase64: String?): String = answer(task, facts)
    }

    @Test fun dumpPrompts() {
        val out = System.getenv("WINGMAN_PROMPT_DUMP") ?: return
        val f = Prefs::class.java.getDeclaredField("sp"); f.isAccessible = true; f.set(Prefs, MemPrefs())
        val mf = Memory::class.java.getDeclaredField("sp"); mf.isAccessible = true; mf.set(Memory, MemPrefs())
        if (System.getenv("WINGMAN_PROMPT_DUMP_MEMORY") == "1") {      // a phone that has learned: own texts and 20 picks
            var n = 0; Prefs.deviceId = "seed"; while (Memory.holdout()) Prefs.deviceId = "seed" + n++
            val kabir = Memory.chatKey("WhatsApp", "Kabir")
            listOf("arre bhai chill kr", "haan theek h, dekhte h", "kya scene h aaj", "mai aa rha 10 min me", "lol sahi h").forEach { Memory.keepSent(kabir, it) }
            listOf("haha ok fine", "nah you're wrong lol", "omg same").forEach { Memory.keepSent(Memory.chatKey("Tinder", "Riya"), it) }
            repeat(20) { Memory.picked(Memory.chatKey("Tinder", "Riya"), "Playful", "haha ok fine you win", "send") }
        }
        System.getenv("WINGMAN_PROMPT_DUMP_GENDER")?.let { Prefs.myGender = it }
        val lines = StringBuilder()
        for (c in cases) {
            var task = ""; var facts = JSONObject()
            ReplyEngine.clientOverride = capture { t, f -> task = t; facts = f; """{"mood":"x","replies":[{"tone":"x","text":"x"}]}""" }
            runBlocking { ReplyEngine.suggest(c.transcript, c.contact, c.app, c.tone, c.instruction, "auto", null, c.kind) }
            lines.append(JSONObject().put("id", c.id).put("task", task).put("facts", facts)).append('\n')
        }
        Prefs.awayMode = "chat"
        for (c in awayCases) {
            var task = ""; var facts = JSONObject()
            ReplyEngine.clientOverride = capture { t, f -> task = t; facts = f; """{"skip":false,"reply":"x"}""" }
            runBlocking { ReplyEngine.awayReply(c.transcript, c.contact ?: "", c.app, false) }
            lines.append(JSONObject().put("id", c.id).put("task", task).put("facts", facts)).append('\n')
        }
        File(out).writeText(lines.toString())
    }
}
