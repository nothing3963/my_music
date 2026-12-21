package com.github.nothing3963.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayCountFmtTest {
    @Test fun fmtPlayCountWan() {
        assertEquals("♪ 343.8万", fmtPlayCountNet(3437626L))
        assertEquals("♪ 9999", fmtPlayCountNet(9999L))
        assertEquals("", fmtPlayCountNet(0L))
    }
}
