package com.wingman.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GenderTest {
    @Test fun womanFromHinglish() = assertEquals(Gender.WOMAN, Gender.guess(listOf(
        "haan main kal aa jaungi", "abhi kar rahi hu", "thak gayi hu yaar", "ok", "main bhi gayi thi wahan")))

    @Test fun manFromHinglish() = assertEquals(Gender.MAN, Gender.guess(listOf(
        "bhai main 10 min me pahunch jaunga", "kr rha hu", "kal call karunga", "haan")))

    @Test fun womanFromDevanagari() = assertEquals(Gender.WOMAN, Gender.guess(listOf(
        "मैं कल आऊँगी", "अभी कर रही हूँ", "ठीक है, मैं देख लूँगी")))

    @Test fun unclearStaysUnknown() {
        assertNull(Gender.guess(listOf("ok done", "abhi hu yahan", "sahi hai", "kal milte hai")))
        assertNull(Gender.guess(listOf("kar rahi hu", "karunga", "aa raha hu", "jaungi")))
    }

    // Tamil polite imperatives end in -unga too ("sollunga", "parunga"): not a Hindi future
    @Test fun tamilIsNotMasculine() = assertNull(Gender.guess(listOf("sollunga", "konjam parunga", "vanga sapdalam", "irunga varen")))

    // "wo aayi thi" is about someone else
    @Test fun thirdPersonDoesNotCount() = assertNull(Gender.guess(listOf("wo aayi thi kal", "didi gayi thi", "mummy ready thi")))

    @Test fun fixSwitchesOnlyTheUsersOwnVerbs() {
        assertEquals("bhai tu dushmani nikal raha hai, chal aa jaungi", Gender.fix("bhai tu dushmani nikal raha hai, chal aa jaunga", Gender.WOMAN))
        assertEquals("Haan mummy, kar rahi hu. main thak gayi thi", Gender.fix("Haan mummy, kar raha hu. main thak gaya tha", Gender.WOMAN))
        assertEquals("Rahi hoon bas, tod dungi", Gender.fix("Raha hoon bas, tod dunga", Gender.WOMAN))
        assertEquals("मैं कल आऊँगी, अभी कर रही हूँ", Gender.fix("मैं कल आऊँगा, अभी कर रहा हूँ", Gender.WOMAN))
        assertEquals("wo aa rahi hai, main aa raha hu", Gender.fix("wo aa rahi hai, main aa rahi hu", Gender.MAN))
        assertEquals("aa jaunga", Gender.fix("aa jaunga", null))
        assertEquals("aa jaunga", Gender.fix("aa jaunga", Gender.NEUTRAL))
    }
}
