package com.wingman.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReferralTest {
    @Test fun readsTheCodeFromAFriendsLink() {
        assertEquals("ABC234", Referral.codeFrom("utm_source=friend&utm_content=ABC234"))
        assertEquals("ABC234", Referral.codeFrom("utm_content=abc234&utm_source=friend"))
        assertEquals("ABC234", Referral.codeFrom("utm_source=friend&utm_content=ABC234&utm_medium=x"))
    }

    @Test fun ignoresOtherInstalls() {
        assertNull(Referral.codeFrom(null))
        assertNull(Referral.codeFrom(""))
        assertNull(Referral.codeFrom("utm_source=google-play&utm_medium=organic"))
        assertNull(Referral.codeFrom("utm_source=friend"))
        assertNull(Referral.codeFrom("utm_source=friend&utm_content=<script>"))
    }
}
