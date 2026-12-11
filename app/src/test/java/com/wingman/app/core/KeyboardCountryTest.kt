package com.wingman.app.core

import helium314.keyboard.wingman.WingmanLanguages
import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardCountryTest {
    private fun of(sim: String, vararg languages: String) = WingmanLanguages.default(languages.toList(), sim)

    @Test fun eachCountryStartsWithItsOwnKeyboard() {
        assertEquals(setOf("hinglish"), of("in", "en"))
        assertEquals(setOf("hinglish"), of("", "en"))          // no SIM: as before
        assertEquals(setOf("vietnamese"), of("vn", "en"))
        assertEquals(setOf("vietnamese"), of("", "vi", "en"))
        assertEquals(setOf("banglish"), of("bd", "bn"))
        assertEquals(emptySet<String>(), of("us", "en"))
    }
}
