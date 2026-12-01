package br.paulo.tvlauncher.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphonesRulesTest {
    @Test fun pausaSoComRegraLigadaESomTocando() {
        assertTrue(HeadphonesRules.shouldPause(enabled = true, musicActive = true))
        assertFalse(HeadphonesRules.shouldPause(enabled = true, musicActive = false))
        assertFalse(HeadphonesRules.shouldPause(enabled = false, musicActive = true))
    }
}
