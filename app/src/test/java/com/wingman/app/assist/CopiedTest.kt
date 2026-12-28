package com.wingman.app.assist

import org.junit.Assert.assertEquals
import org.junit.Test

class CopiedTest {
    @Test fun oneMessageIsTheirsUnlessTheUserSaysSo() {
        assertEquals("Them: kal aa rahi ho?", Copied.transcript(" kal aa rahi ho? ", mine = false))
        assertEquals("Me: kal aa rahi ho?", Copied.transcript("kal aa rahi ho?", mine = true))
        assertEquals("Me: pehli line\ndoosri line", Copied.transcript("pehli line\ndoosri line", mine = true))
        assertEquals("not a WhatsApp copy", "Them: [note] Riya: hi", Copied.transcript("[note] Riya: hi", mine = false))
        assertEquals("Them: time 10:42 hai: chalo", Copied.transcript("time 10:42 hai: chalo", mine = false))
    }

    private val two = "[28/12, 10:41 pm] Atul: kal free ho?\n[28/12, 10:42 pm] Riya: haan\nkab milna hai?"

    @Test fun severalMessagesKeepTheirWriters() {
        assertEquals("Me: kal free ho?\nThem: haan\nkab milna hai?", Copied.transcript(two, mine = false))
        assertEquals("the last one is the user's", "Them: kal free ho?\nMe: haan\nkab milna hai?", Copied.transcript(two, mine = true))
        assertEquals("the name decides", "Me: kal free ho?\nThem: haan\nkab milna hai?", Copied.transcript(two, mine = true, myName = "atul"))
        assertEquals("Them: hi\nThem: suno", Copied.transcript("[28/12/26, 22:41:05] Riya: hi\n[28/12/26, 22:41:09] Riya: suno", mine = false))
        assertEquals("Me: hi\nMe: suno", Copied.transcript("[28/12, 22:41] Atul: hi\n[28/12, 22:42] Atul: suno", mine = true))
    }

    @Test fun inAGroupNobodyIsTakenForTheUserByGuess() {
        val g = "[28/12, 22:41] Riya: hi\n[28/12, 22:42] Neha: party?\n[28/12, 22:43] Kabir: haan"
        assertEquals("Them: Riya: hi\nThem: Neha: party?\nThem: Kabir: haan", Copied.transcript(g, mine = false))
        assertEquals("Them: Riya: hi\nMe: party?\nThem: Kabir: haan", Copied.transcript(g, mine = false, myName = "Neha"))
    }
}
