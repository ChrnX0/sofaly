package br.paulo.tvlauncher.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHandoverRulesTest {
    private val leanback = "android.intent.category.LEANBACK_LAUNCHER"
    private val home = "android.intent.category.HOME"

    @Test fun seguraAHomeSoSemDevolver() {
        assertTrue(HomeHandoverRules.seguraHome(launcherxAtivo = true, devolvida = false))
        assertFalse(HomeHandoverRules.seguraHome(launcherxAtivo = true, devolvida = true))
        assertFalse(HomeHandoverRules.seguraHome(launcherxAtivo = false, devolvida = false))
        assertFalse(HomeHandoverRules.seguraHome(launcherxAtivo = false, devolvida = true))
    }

    @Test fun homeFixaDoDonoSaiQuandoDevolvida() {
        assertTrue(HomeHandoverRules.fixaHomeDoDono(false))
        assertFalse(HomeHandoverRules.fixaHomeDoDono(true))
    }

    @Test fun soAbrirPeloIconeRetoma() {
        assertTrue(HomeHandoverRules.retomaPeloIcone(true, setOf(leanback)))
        assertTrue(HomeHandoverRules.retomaPeloIcone(true, setOf(leanback, "android.intent.category.DEFAULT")))
        assertFalse("aberto como HOME não retoma", HomeHandoverRules.retomaPeloIcone(true, setOf(home, leanback)))
        assertFalse(HomeHandoverRules.retomaPeloIcone(true, setOf(home)))
        assertFalse(HomeHandoverRules.retomaPeloIcone(true, emptySet()))
        assertFalse("sem devolução não há o que retomar", HomeHandoverRules.retomaPeloIcone(false, setOf(leanback)))
    }

    @Test fun chaveNaoMudaPorqueEstaGravadaNaTv() { assertEquals("home_devolvida", HomeHandoverRules.CHAVE) }
}
