package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * "Voltar para a HOME" é sempre [Home.irParaHome]. O GLOBAL_ACTION_HOME abre a HOME do Google (prioridade 2) e só um
 * evento de janela a troca pela nossa: na Sala (24/12/2026) a troca não veio e ela ficou na frente por 57 s.
 */
class HomeIntentGateTest {
    /** Quem ainda usa a ação do sistema, e por quê. */
    private val excecoes = mapOf(
        "TravaCartaoTv.kt" to "abre a nossa tela por Intent logo em seguida, sem depender do evento de janela",
    )

    @Test fun ninguemVoltaParaAHomePelaAcaoDoSistema() {
        val usam = CodeSource.all()
            .filter { "performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)" in it.readText() }.map { it.name }.toSet()
        assertEquals("use Home.irParaHome", excecoes.keys, usam)
    }
}
