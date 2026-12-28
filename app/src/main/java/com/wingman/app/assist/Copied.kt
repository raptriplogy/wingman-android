package com.wingman.app.assist

/**
 * A copied message, as lines for the AI ("Me: …", "Them: …"). Nothing on the phone tells who wrote it, so it is the other
 * person's (the panel asks for their message) unless the user says it is [mine] with the panel's switch.
 *
 * Several WhatsApp messages copied together come with names ("[28/12, 10:42 pm] Riya: kal aa rahi ho?"). Then the last one is
 * the message meant, and between two people the other name is the other side. [myName] (Settings) settles it when it is there.
 */
object Copied {
    private val head = Regex("""^\u200E?\[[^\]\n]{6,40}] ([^:\n]{1,60}): (.*)$""")

    fun transcript(text: String, mine: Boolean, myName: String = ""): String {
        val msgs = ArrayList<Pair<String, String>>()
        for (l in text.trim().lines()) {
            val m = head.find(l)
            if (m != null) msgs += m.groupValues[1].trim() to m.groupValues[2]
            else if (msgs.isEmpty()) return (if (mine) "Me: " else "Them: ") + text.trim()       // an ordinary copy: one message
            else msgs[msgs.size - 1] = msgs.last().let { it.first to it.second + "\n" + l }
        }
        val names = msgs.map { it.first }.distinct()
        val last = msgs.last().first
        val me = names.firstOrNull { myName.isNotBlank() && it.equals(myName.trim(), ignoreCase = true) }
            ?: if (mine) last else names.singleOrNull { it != last }
        // in a group the names say who is who
        return msgs.joinToString("\n") { (n, t) -> if (n == me) "Me: $t" else "Them: " + (if (names.size > 2) "$n: " else "") + t }
    }
}
