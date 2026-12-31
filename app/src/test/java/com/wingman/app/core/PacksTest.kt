package com.wingman.app.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PacksTest {
    @Test fun `the server decides which packs are sold, cheapest first`() {
        val got = Billing.packsFrom("""[{"id":"mega","name":"Mega","amount":29900,"replies":1200},{"id":"tiny","name":"Tiny","amount":900,"replies":30}]""")
        assertEquals(listOf("tiny", "mega"), got.map { it.id })
        assertEquals("wingman_pack_mega", got[1].product)
        assertEquals(299, got[1].rupees)
    }

    @Test fun `nothing usable from the server shows the built-in packs`() {
        for (json in listOf("", "[]", "not json", """[{"id":"x"}]""")) assertEquals(listOf(9, 19, 49, 99, 149, 199, 299, 499), Billing.packsFrom(json).map { it.rupees })
    }

    @Test fun `every built-in pack is about 25 paise a set`() {
        for (p in Billing.packsFrom("")) assertEquals(p.rupees * 4.0, p.replies.toDouble(), 6.0)
    }
}
