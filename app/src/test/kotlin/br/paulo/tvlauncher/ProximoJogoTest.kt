package br.paulo.tvlauncher

import br.paulo.tvlauncher.games.ProximoJogo
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Próximo jogo do "Meu time" na cápsula de avisos da HOME e no protetor (ideia 12). */
class ProximoJogoTest {
    private val h = 3_600_000L
    private val agora = 1_763_000_000_000L
    private val palavras = listOf("Flamengo", "Fórmula 1")

    private fun jogo(titulo: String, emH: Double, palavra: String = "Flamengo", duracaoH: Double = 2.0) =
        ProximoJogo.Item(titulo, agora + (emH * h).toLong(), agora + ((emH + duracaoH) * h).toLong(), palavra)

    @Test fun escolheOMaisProximoDentroDe24h() {
        val a = jogo("Flamengo x Palmeiras", 5.0)
        val b = jogo("Fórmula 1: GP de São Paulo", 3.0, "Fórmula 1")
        val c = jogo("Vasco x Flamengo", 30.0)
        assertEquals(b, ProximoJogo.escolher(listOf(a, c, b), palavras, agora))
        assertEquals(a, ProximoJogo.escolher(listOf(a, c), palavras, agora))
        assertNull("depois de 24 h não entra", ProximoJogo.escolher(listOf(c), palavras, agora))
    }

    @Test fun jogoEmAndamentoContaJaAcabadoNao() {
        val emAndamento = jogo("Flamengo x Palmeiras", -1.0)
        val acabou = jogo("Flamengo x Santos", -3.0)
        assertEquals(emAndamento, ProximoJogo.escolher(listOf(acabou, emAndamento), palavras, agora))
        assertNull(ProximoJogo.escolher(listOf(acabou), palavras, agora))
    }

    @Test fun soComPalavraDoMeuTime() {
        val manual = jogo("Flamengo x Palmeiras", 2.0, palavra = "")
        assertNull("lembrete marcado à mão não entra", ProximoJogo.escolher(listOf(manual), palavras, agora))
        val auto = jogo("Flamengo x Palmeiras", 2.0)
        assertNull("sem palavras salvas, nada", ProximoJogo.escolher(listOf(auto), emptyList(), agora))
        assertNull("palavra apagada no painel some na hora", ProximoJogo.escolher(listOf(auto), listOf("Palmeiras"), agora))
        // A palavra salva com outro acento/caixa ainda vale.
        assertEquals(auto, ProximoJogo.escolher(listOf(auto), listOf("flamengo"), agora))
    }

    @Test fun textoCurtoNoFusoDaTv() {
        val utc = TimeZone.getTimeZone("UTC")
        val inicio = 1_700_000_000_000L - 1_700_000_000_000L % (24 * h) + 21 * h + 30 * 60_000L   // 21:30 UTC
        val i = ProximoJogo.Item("Flamengo x Palmeiras", inicio, inicio + 2 * h, "Flamengo")
        assertEquals("Flamengo × Palmeiras · 21:30", ProximoJogo.texto(i, utc))
        assertEquals("Flamengo × Palmeiras · 18:30", ProximoJogo.texto(i, TimeZone.getTimeZone("GMT-03:00")))
    }

    /**
     * Caça r26 (descanso): a janela é de 24 h, então o jogo pode ser amanhã. Às 20:00, "· 15:00" sozinho parecia um jogo
     * que já passou; agora diz "amanhã" e a hora vem no 12/24 h da TV ([hora]).
     */
    @Test fun textoDizAmanhaENoFormatoDaTv() {
        val utc = TimeZone.getTimeZone("UTC")
        val meiaNoite = 1_700_000_000_000L - 1_700_000_000_000L % (24 * h)
        val hm = { ms: Long -> java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).apply { timeZone = utc }.format(java.util.Date(ms)) }
        val amanha15 = ProximoJogo.Item("Flamengo x Palmeiras", meiaNoite + 39 * h, meiaNoite + 41 * h, "Flamengo")
        assertEquals("Flamengo × Palmeiras · amanhã 3:00 PM", ProximoJogo.texto(amanha15, meiaNoite + 20 * h, utc, "amanhã", hm))
        val hoje21 = ProximoJogo.Item("Flamengo x Palmeiras", meiaNoite + 21 * h, meiaNoite + 23 * h, "Flamengo")
        assertEquals("Flamengo × Palmeiras · 9:00 PM", ProximoJogo.texto(hoje21, meiaNoite + 20 * h, utc, "amanhã", hm))
        // Em andamento desde ontem (começou 23:00, agora 00:30): só a hora, sem "amanhã".
        val ontem = ProximoJogo.Item("Flamengo x Palmeiras", meiaNoite - h, meiaNoite + h, "Flamengo")
        assertEquals("Flamengo × Palmeiras · 11:00 PM", ProximoJogo.texto(ontem, meiaNoite + h / 2, utc, "amanhã", hm))
    }

    @Test fun tituloLimpo() {
        assertEquals("Flamengo × Palmeiras", ProximoJogo.titulo("Flamengo x Palmeiras"))
        assertEquals("Flamengo × Palmeiras", ProximoJogo.titulo("Brasileirão: Flamengo vs Palmeiras"))
        assertEquals("Flamengo × Palmeiras", ProximoJogo.titulo("Flamengo  X  Palmeiras"))
        // Sem "×" depois dos dois-pontos, fica o título inteiro.
        assertEquals("Fórmula 1: GP de São Paulo", ProximoJogo.titulo("Fórmula 1: GP de São Paulo"))
        val longo = ProximoJogo.titulo("Campeonato: Clube de Regatas do Flamengo x Sociedade Esportiva Palmeiras")
        assertEquals(ProximoJogo.MAX_TITULO, longo.length)
        assertEquals('…', longo.last())
    }

    /** Corte no meio de um emoji (2 unidades UTF-16) deixava um surrogate sozinho antes do "…" (vira quadradinho na pílula). */
    @Test fun tituloCortadoNaoPartePar() {
        val nome = "A".repeat(34) + "\uD83C\uDFC6 final do campeonato x Time B"
        val t = ProximoJogo.titulo(nome)
        assertTrue(t.length <= ProximoJogo.MAX_TITULO)
        assertEquals('…', t.last())
        assertTrue("surrogate solto: $t", t.none { it.isSurrogate() })
    }
}
