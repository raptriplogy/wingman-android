package com.wingman.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The look a phone starts with, the migration of phones that had Wingman before looks, and the launcher switch. */
class LookTest {
    @Test fun newInstallStartsInClassic() {
        val s = Looks.start(saved = null, onboarded = false)!!
        assertEquals(Look.CLASSIC, s.look)
        assertFalse(s.showNewLooksCard)
    }

    @Test fun existingUserStaysOnClassicAndSeesTheCard() {
        val s = Looks.start(saved = null, onboarded = true)!!
        assertEquals(Look.CLASSIC, s.look)
        assertTrue(s.showNewLooksCard)
    }

    @Test fun aSavedLookIsKept() {
        for (l in Look.values()) {
            assertNull(Looks.start(saved = l.id, onboarded = true))
            assertNull(Looks.start(saved = l.id, onboarded = false))
        }
    }

    @Test fun anUnknownSavedLookIsTreatedAsNone() {
        assertEquals(Look.CLASSIC, Looks.start(saved = "raat", onboarded = true)!!.look)
        assertEquals(Look.CLASSIC, Looks.start(saved = "", onboarded = false)!!.look)
    }

    @Test fun idsRoundTrip() {
        for (l in Look.values()) assertEquals(l, Look.of(l.id))
        assertNull(Look.of(null))
    }

    @Test fun exactlyOneLauncherEntryIsOnAndItComesFirst() {
        for (l in Look.values()) {
            val sw = Looks.iconSwitches(l)
            assertEquals(Look.values().size + Looks.LEGACY_ALIASES.size, sw.size)
            assertEquals(l.alias to true, sw.first())             // the new one is switched on before the others go off
            assertEquals(1, sw.count { it.second })
            assertEquals((Look.values().map { it.alias } + Looks.LEGACY_ALIASES).toSet(), sw.map { it.first }.toSet())
        }
    }

    @Test fun theManifestTurnsOnClassicsOldEntry() {
        // on an update the entry existing tasks and pinned icons use must stay on; new installs start there too
        assertEquals(Look.CLASSIC, Looks.MANIFEST_ICON)
        assertEquals(Look.CLASSIC, Looks.DEFAULT)
    }

    @Test fun flirtyOnlyInDatingApps() {
        fun tones(app: String) = com.wingman.app.a11y.OverlayController.quickTones(app).map { it.second }
        assertFalse("Flirty" in tones("WhatsApp"))
        assertFalse("Flirty" in tones("Slack"))
        assertTrue("Flirty" in tones("Tinder"))
        assertTrue("Flirty" in tones("Hinge"))
        assertEquals("Flirty", tones("Bumble")[1])          // next to Best
    }

    @Test fun classicKeepsTheOldLauncherName() {
        // icons pinned before looks existed point at .ui.MainActivity: that must stay a launcher entry (Classic's)
        assertEquals("com.wingman.app.ui.MainActivity", Look.CLASSIC.alias)
    }

    @Test fun iconWaitsForTheGuideAndForOtherAppsOnTop() {
        val me = "com.wingman.app"
        assertFalse(Looks.canSwitchIcon(onboarded = false, tops = listOf(me), ownPackage = me))
        assertTrue(Looks.canSwitchIcon(onboarded = true, tops = listOf(me), ownPackage = me))
        assertTrue(Looks.canSwitchIcon(onboarded = true, tops = emptyList(), ownPackage = me))
        assertTrue(Looks.canSwitchIcon(onboarded = true, tops = listOf(null), ownPackage = me))
        // Accessibility settings or Google Play opened from Wingman, on top of its task
        assertFalse(Looks.canSwitchIcon(onboarded = true, tops = listOf("com.android.settings"), ownPackage = me))
        assertFalse(Looks.canSwitchIcon(onboarded = true, tops = listOf(me, "com.android.vending"), ownPackage = me))
    }

    @Test fun flirtyStartsOnBestWhereThereIsNoFlirtyChip() {
        fun start(t: String, kind: String, app: String) = com.wingman.app.a11y.OverlayController.startingTone(t, kind, app)
        assertEquals("Mix", start("Flirty", "chat", "WhatsApp"))
        assertEquals("Mix", start("Flirty", "email", "Gmail"))
        assertEquals("Flirty", start("Flirty", "chat", "Tinder"))
        assertEquals("Funny", start("Funny", "chat", "WhatsApp"))
    }

    @Test fun settingsShowsThePanelsToneNames() {
        val t = com.wingman.app.core.Tones
        assertEquals("Best", t.label("Mix"))
        assertEquals("Friendly", t.label("Warm"))
        assertEquals("Say no", t.label("Say no nicely"))
        assertEquals("Sorry", t.label("Apologise"))
        assertEquals("Funny", t.label("Funny"))
    }
}
