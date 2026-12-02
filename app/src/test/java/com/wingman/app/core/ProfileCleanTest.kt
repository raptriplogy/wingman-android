package com.wingman.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

/** The general style profile keeps typing habits only: no people, pet names or quoted phrases from a chat. */
class ProfileCleanTest {
    @Test fun dropsNamesPetNamesAndLongQuotes() {
        val raw = """- Mixes Hinglish and English in Roman script
- Short forms like "kr", "nhi", "h"
- Calls Rohan bhai a lot
- Often says "khana kha liya maine aap"
- Uses jaan with one person
- Rarely uses capitals; 1-2 emoji per message"""
        val clean = ReplyEngine.cleanProfile(raw, listOf("Rohan", "Mummy"))
        assertEquals(
            """- Mixes Hinglish and English in Roman script
- Short forms like "kr", "nhi", "h"
- Rarely uses capitals; 1-2 emoji per message""", clean
        )
    }
}
