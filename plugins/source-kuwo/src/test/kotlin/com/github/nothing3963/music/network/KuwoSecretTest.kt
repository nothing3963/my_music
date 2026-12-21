package com.github.nothing3963.music.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KuwoSecretTest {
    // Expected value computed by the reference JS-semantics replica (secret.js port).
    @Test fun deterministicVector() {
        val s = KuwoSecret.computeWithSeed(
            "6thcHSrps2TzJDKycdA7aF6CZSHNzFBt",
            "Hm_Iuvt_cdb524f42f23cer9b268564v7y735ewrq2324",
            12345678L
        )
        assertEquals(
            "1524e3c159741a5bad17f4eb01fefa546babb0e056bcaa4453d333d7fcc027f800bc614e",
            s
        )
    }

    @Test fun formatAndRandomSeedSuffix() {
        val name = "Hm_Iuvt_cdb524f42f23cer9b268564v7y735ewrq2324"
        val value = "6thcHSrps2TzJDKycdA7aF6CZSHNzFBt"
        val s = KuwoSecret.compute(value, name)
        assertNotNull(s)
        assertEquals(value.length * 2 + 8, s!!.length)
        assertTrue(s.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test fun emptyNameReturnsNull() {
        assertEquals(null, KuwoSecret.compute("abc", ""))
    }
}
