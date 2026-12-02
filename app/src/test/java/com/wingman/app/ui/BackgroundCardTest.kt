package com.wingman.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When Home's background card goes away (backgroundCardGone in HomePage.kt). */
class BackgroundCardTest {
    @Test fun otherPhonesAskOnlyForAway() {
        // the bubble works with the screen on: with Away off there is nothing to ask for
        assertTrue(backgroundCardGone(xiaomi = false, exempt = false, xiaomiSetupSeen = false, saidDone = false, awayOn = false))
        assertFalse(backgroundCardGone(xiaomi = false, exempt = false, xiaomiSetupSeen = false, saidDone = false, awayOn = true))
        assertTrue(backgroundCardGone(xiaomi = false, exempt = true, xiaomiSetupSeen = false, saidDone = false, awayOn = true))
        // "I've done this" only exists on Xiaomi: elsewhere Android's answer decides
        assertFalse(backgroundCardGone(xiaomi = false, exempt = false, xiaomiSetupSeen = true, saidDone = true, awayOn = true))
    }

    @Test fun keyboardOnlyNeedsNothing() {
        // the keyboard is kept running by Android: with auto-reply and the bubble off there is nothing to ask for, even on Xiaomi
        for (xiaomi in listOf(false, true))
            assertTrue(backgroundCardGone(xiaomi = xiaomi, exempt = false, xiaomiSetupSeen = false, saidDone = false, awayOn = false, bubbleOn = false))
    }

    @Test fun xiaomiNeedsItsOwnSettingsForAwayOrTheBubble() {
        // Xiaomi closes auto-reply and the bubble alike
        for ((away, bubble) in listOf(true to false, false to true, true to true)) {
            assertFalse(backgroundCardGone(xiaomi = true, exempt = true, xiaomiSetupSeen = false, saidDone = false, awayOn = away, bubbleOn = bubble))
            assertTrue(backgroundCardGone(xiaomi = true, exempt = true, xiaomiSetupSeen = true, saidDone = false, awayOn = away, bubbleOn = bubble))
            // Xiaomi's own battery saver may never show up as allowed to Android: the person's word ends it
            assertTrue(backgroundCardGone(xiaomi = true, exempt = false, xiaomiSetupSeen = true, saidDone = true, awayOn = away, bubbleOn = bubble))
            assertFalse(backgroundCardGone(xiaomi = true, exempt = false, xiaomiSetupSeen = true, saidDone = false, awayOn = away, bubbleOn = bubble))
        }
    }
}
