package com.wingman.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BrandTest {
    @Test fun brandsFromMakerAndBrand() {
        assertEquals(Perms.Brand.VIVO, Perms.brandOf("vivo", "iQOO"))
        assertEquals(Perms.Brand.VIVO, Perms.brandOf("iQOO", "iQOO"))
        assertEquals(Perms.Brand.OPPO, Perms.brandOf("realme", "realme"))
        assertEquals(Perms.Brand.OPPO, Perms.brandOf("OnePlus", "OnePlus"))
        assertEquals(Perms.Brand.XIAOMI, Perms.brandOf("Xiaomi", "POCO"))
        assertEquals(Perms.Brand.TRANSSION, Perms.brandOf("INFINIX MOBILITY LIMITED", "Infinix"))
        assertEquals(Perms.Brand.SAMSUNG, Perms.brandOf("samsung", "samsung"))
        assertEquals(Perms.Brand.STOCK, Perms.brandOf("Google", "google"))
        assertEquals(Perms.Brand.STOCK, Perms.brandOf("motorola", "motorola"))
    }

    @Test fun pathsPerBrand() {
        assertEquals("Downloaded services → Wingman reply bubble → switch ON", Perms.bubblePathShort(Perms.Brand.VIVO))
        assertEquals("Installed apps → Wingman reply bubble → top switch ON", Perms.bubblePathShort(Perms.Brand.SAMSUNG))
        assertEquals("Wingman reply bubble → switch ON", Perms.bubblePathShort(Perms.Brand.STOCK))
    }
}
