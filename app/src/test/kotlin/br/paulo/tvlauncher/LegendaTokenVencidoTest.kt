package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.LegendaBaixar
import br.paulo.tvlauncher.player.LegendaExterna
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import br.paulo.tvlauncher.telas.RedeDeTeste
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * O token do OpenSubtitles venceu com o player ainda aberto (24/12/2026): o 401 era lido como "conta recusada" e a pessoa
 * ia conferir uma senha certa. Caminho de verdade (conta cifrada, login, pedido, arquivo .srt); só a rede é de mentira.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class LegendaTokenVencidoTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val legenda = LegendaExterna.Candidata(7L, "pt-BR", "Filme", baixadas = 0, surdos = false)
    private var logins = 0
    private var instalouChaveiro = false
    /** Quantos logins o servidor exige para o token de agora valer. */
    private var valeDesde = 1

    @Before fun antes() {
        // O chaveiro de mentira é global na JVM: quem o instalou o tira no fim (UnreadableStoreTest depende de NÃO haver).
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar()
        LegendaBaixar.definirConta(ctx, LegendaBaixar.Conta("chaveDeTeste1234", "alguem", "senha")).getOrThrow()
        RedeDeTeste.ligarComCodigo { u ->
            when {
                u.endsWith("/login") -> { logins++; 200 to """{"token":"t$logins"}""" }
                u.endsWith("/download") -> if (logins >= valeDesde) 200 to """{"link":"https://exemplo.invalid/l.srt"}""" else 401 to """{"message":"invalid token"}"""
                u.endsWith("/l.srt") -> 200 to "1\n00:00:01,000 --> 00:00:02,000\nOi\n"
                else -> null
            }
        }
    }

    @After fun depois() {
        RedeDeTeste.desligar(); LegendaBaixar.definirConta(ctx, null)
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    @Test fun tokenVencidoEntraDeNovoEBaixa() {
        assertTrue(LegendaBaixar.baixar(ctx, "vod:1", legenda).isSuccess)
        assertEquals(1, logins)
        valeDesde = 2   // o token de antes deixou de valer
        val r = LegendaBaixar.baixar(ctx, "vod:2", legenda)
        assertEquals("sem erro de conta", null, r.exceptionOrNull())
        assertEquals(2, logins)
    }

    @Test fun contaRecusadaDeVerdadeContinuaDizendoIssoSemInsistir() {
        valeDesde = Int.MAX_VALUE
        assertTrue(LegendaBaixar.baixar(ctx, "vod:1", legenda).isFailure)
        assertEquals("token novo recusado: não entra outra vez no mesmo pedido", 1, logins)
    }
}
