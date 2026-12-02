package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Posicao
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Corridas do Armazém do player (caça 02/12/2026): a tela e a sincronia gravavam a cópia que tinham lido antes e
 * apagavam o que o outro caminho gravou no meio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ArmazemSemSobrescreverTest {
    private val ctx get() = RuntimeEnvironment.getApplication()

    @Test fun fichaDeSerieNaoApagaOQueOPlayerGravou() {
        val a1 = Posicao(1_000, 60_000, 1)
        PlayerArmazem.definirPosicoes(ctx, mapOf("ep1" to a1))
        val naTela = PlayerArmazem.posicoes(ctx)                     // a ficha leu
        PlayerArmazem.definirPosicao(ctx, "ep2", Posicao(5_000, 60_000, 2))   // o player gravou depois
        val visto = Posicao(60_000, 60_000, 3)
        PlayerArmazem.aplicarMudancas(ctx, naTela, naTela + ("ep1" to visto))   // a ficha marca ep1 como visto
        val disco = PlayerArmazem.posicoes(ctx)
        assertEquals(setOf("ep1", "ep2"), disco.keys)
        assertEquals(visto.ms, disco["ep1"]?.ms)
    }

    @Test fun desmarcarTiraSoOQueATelaTirou() {
        PlayerArmazem.definirPosicoes(ctx, mapOf("ep1" to Posicao(1, 10, 1), "ep2" to Posicao(2, 10, 1)))
        val naTela = PlayerArmazem.posicoes(ctx)
        PlayerArmazem.definirPosicao(ctx, "ep3", Posicao(3, 10, 2))
        PlayerArmazem.aplicarMudancas(ctx, naTela, naTela - "ep1")
        assertEquals(setOf("ep2", "ep3"), PlayerArmazem.posicoes(ctx).keys)
    }

    @Test fun interesseDaTelaNaoApagaOQueASincroniaTrouxe() {
        PlayerArmazem.definirInteresses(ctx, false, linkedSetOf("a"))
        PlayerArmazem.definirInteresses(ctx, false, linkedSetOf("s", "a"))   // a sincronia trouxe "s"
        PlayerArmazem.mudarInteresses(ctx, false) { LinkedHashSet(it).apply { add("b") } }   // a tela marca "b"
        assertEquals(setOf("s", "a", "b"), PlayerArmazem.interesses(ctx, false))
    }
}
