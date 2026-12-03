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

    /**
     * Caça de defeitos (02/12/2026): na prefs "launcher" o marcador entrava no Desfazer (virava sem soltar/refixar a HOME do
     * dono) e no backup (ia para outra TV). Agora tem prefs própria, fora dos dois; a cópia antiga não vira passo.
     */
    @Test fun marcadorForaDoDesfazer() {
        assertEquals("launcher", HomeHandoverRules.PREFS_ANTIGA)
        assertTrue(HomeHandoverRules.PREFS !in br.paulo.tvlauncher.DesfazerRegras.PREFS_VIGIADAS)
        assertEquals(null, br.paulo.tvlauncher.DesfazerRegras.categoria(HomeHandoverRules.PREFS, HomeHandoverRules.CHAVE))
        assertEquals(null, br.paulo.tvlauncher.DesfazerRegras.categoria("launcher", HomeHandoverRules.CHAVE))
        // As outras escolhas da "launcher" continuam no Desfazer.
        assertEquals(br.paulo.tvlauncher.DesfazerRegras.Categoria.AJUSTE, br.paulo.tvlauncher.DesfazerRegras.categoria("launcher", "tema"))
    }

    @Test fun migracaoTrazOQueODia1Gravou() {
        assertTrue(HomeHandoverRules.migrado(true))
        assertFalse(HomeHandoverRules.migrado(false))
        assertFalse("sem marcador = não devolvida", HomeHandoverRules.migrado(null))
    }
}
