package com.wingman.app.style

import org.junit.Assert.assertEquals
import org.junit.Test

class WhoIsMeTest {
    private fun me(file: String?, vararg senders: String, known: String = "") = StyleChats.meIn(file, senders.toList(), known)

    @Test fun aChatOfTwoNeedsNoQuestion() {
        assertEquals("Atul", me("WhatsApp Chat with Priya.txt", "Atul", "Priya"))
        assertEquals("Atul", me("WhatsApp Chat with Priya.txt", "Priya", "Atul"))
        assertEquals("Atul", me("WhatsApp Chat - Priya ❤️.zip", "Priya ❤️", "Atul"))
        assertEquals("Atul", me("WhatsApp Chat with Priya (2).txt", "Priya", "Atul"))
        assertEquals("Atul", me("WhatsApp Chat with +91 98765 43210.txt", "+91 98765 43210", "Atul"))
        assertEquals("another language", "Atul", me("Priya के साथ WhatsApp चैट.txt", "Priya", "Atul"))
        assertEquals("both names alike", "Priya S", me("WhatsApp Chat with Priya.txt", "Priya", "Priya S"))
        assertEquals("the file beats an old name", "Atul G", me("WhatsApp Chat with Atul.txt", "Atul", "Atul G", known = "Atul"))
    }

    @Test fun aGroupUsesTheNameKnownFromBefore() {
        assertEquals("Atul", me("WhatsApp Chat with Family.txt", "Mom", "Atul", "Dad", known = "atul"))
        assertEquals(null, me("WhatsApp Chat with Family.txt", "Mom", "Atul", "Dad"))
        assertEquals("two in a group", null, me("WhatsApp Chat with Family.txt", "Mom", "Atul"))
        assertEquals("only the other person wrote", null, me("WhatsApp Chat with Priya.txt", "Priya"))
        assertEquals("no file name", null, me(null, "Priya", "Atul"))
    }
}
