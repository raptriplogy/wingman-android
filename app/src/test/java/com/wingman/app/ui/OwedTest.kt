package com.wingman.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What Home and Recharge say about a balance below zero, and the history's name for it (HomePage.kt). */
class OwedTest {
    @Test fun saysWhyAndWhatTheNextRechargeLoses() {
        assertTrue(owed(-50).startsWith("Free replies are given once per phone."))
        assertTrue(owed(-50).endsWith(" 50 replies will come off your next recharge."))
        assertTrue(owed(-1).endsWith(" 1 reply will come off your next recharge."))
    }

    @Test fun onlyARefundIsCalledARefund() {
        assertEquals("Refunded", historyLabel("clawback", "pay_123"))
        for (ref in listOf("second-welcome-same-phone", "repeat-account-same-phone"))
            assertEquals("Taken back: this phone already had its free replies", historyLabel("clawback", ref))
        assertEquals("Welcome replies", historyLabel("welcome", "welcome"))
    }
}
