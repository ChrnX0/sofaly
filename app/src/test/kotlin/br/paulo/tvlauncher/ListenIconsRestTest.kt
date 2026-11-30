package br.paulo.tvlauncher

import br.paulo.tvlauncher.listen.IconeOuvir
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ícones de Rádio, Podcasts e Jogos descansam como os da home (30/11/2026): parada, a tela não redesenha sem parar. */
class ListenIconsRestTest {
    @Test fun todosDescansamComoAHome() {
        for (t in IconeOuvir.Tipo.entries) {
            val d = IconeOuvir.descanso(t)
            assertTrue("$t descansa $d ms", d >= br.paulo.tvlauncher.home.WorldMotion.Motion.DESCANSO_MS)
            assertTrue("$t: o descanso é bem maior que o gesto", d >= 5 * IconeOuvir.DURACAO_MS)
        }
    }
}
