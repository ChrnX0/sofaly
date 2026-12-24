package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.Presenca
import br.paulo.tvlauncher.network.Unifi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "Desligar quando todos saírem de casa" (item 256), do roteador ao desligar: um controlador UniFi FALSO devolve a
 * página de clientes (mesmo JSON da API), o relógio anda de 5 em 5 minutos (INTERVALO_MS) e a regra decide a cada passo.
 * Só prova a cadeia pura (leitura -> MACs -> decidir). O desligar real (apagarTela) e a tela acesa são da TV.
 */
class PresencaFluxoTest {
    private val min = 60_000L
    private val celularA = "aa:bb:cc:00:00:01"
    private val celularB = "aa:bb:cc:00:00:02"

    /** Página de clientes do controlador falso, só com os MACs dados (o mesmo formato de [Unifi.lerPaginaAparelhos]). */
    private fun pagina(vararg macs: String): String {
        val itens = macs.mapIndexed { i, m ->
            """{"type":"WIRELESS","id":"id$i","name":"Celular $i","ipAddress":"192.168.0.${20 + i}","macAddress":"${m.uppercase()}"}"""
        }
        return """{"totalCount":${macs.size},"data":[${itens.joinToString(",")}]}"""
    }

    private fun presentes(texto: String): Set<String> =
        Unifi.lerPaginaAparelhos(texto).first.mapNotNull { it.mac?.lowercase() }.toSet()

    /** Roda a conferência de 5 em 5 min por [total] minutos e devolve em que minuto desligou (null = nunca). */
    private fun simular(escolhidos: Set<String>, total: Int, minutosSemTecla: (Int) -> Long = { 99 },
                        telaAcesa: (Int) -> Boolean = { true }, controlador: (Int) -> String?): Int? {
        var desde: Long? = null
        for (t in 0..total step 5) {
            val pres = controlador(t)?.let { presentes(it) }
            val d = Presenca.decidir(pres, escolhidos, desde, t * min, minutosSemTecla(t), telaAcesa(t))
            desde = d.ausenteDesde
            if (d.desligar) return t
        }
        return null
    }

    @Test fun todosSaemEDesligaDepoisDe15Min() {
        val esc = setOf(celularA, celularB)
        // Os dois em casa até o minuto 20; depois somem do roteador.
        val minuto = simular(esc, 120) { t -> if (t <= 20) pagina(celularA, celularB) else pagina() }
        // Ausência vista pela 1ª vez no minuto 25; 15 min depois (40) desliga.
        assertEquals(40, minuto)
    }

    @Test fun umSaiOutroFicaNuncaDesliga() {
        val esc = setOf(celularA, celularB)
        assertNull(simular(esc, 240) { pagina(celularB) })
    }

    @Test fun quemVoltaAntesDos15MinZeraAContagem() {
        val esc = setOf(celularA)
        // Some de 5 a 10, volta em 15 (10 min fora), some de novo de 20 em diante: a contagem recomeça em 20.
        val minuto = simular(esc, 120) { t -> if (t in 5..10 || t >= 20) pagina() else pagina(celularA) }
        assertEquals(35, minuto)
    }

    @Test fun controleApertadoRecentementeSeguraOdesligar() {
        val esc = setOf(celularA)
        // Todos fora desde o início, mas alguém mexeu no controle até o minuto 30 (minutosSemTecla conta de lá).
        val minuto = simular(esc, 120, minutosSemTecla = { t -> maxOf(0, t - 30).toLong() }) { pagina() }
        assertEquals(45, minuto)
    }

    @Test fun roteadorSemRespostaNuncaDesliga() {
        val esc = setOf(celularA)
        assertNull(simular(esc, 240) { null })
        // E a falha no meio zera a contagem: ausente desde 10, roteador cai em 20, volta em 25 -> recomeça em 25.
        val minuto = simular(esc, 120) { t -> if (t == 20) null else if (t < 10) pagina(celularA) else pagina() }
        assertEquals(40, minuto)
    }

    @Test fun telaApagadaNaoDesligaEOutraVezAcesaContaDeNovo() {
        val esc = setOf(celularA)
        assertNull(simular(esc, 240, telaAcesa = { false }) { pagina() })
    }

    @Test fun semAparelhosEscolhidosNuncaDesliga() {
        assertNull(simular(emptySet(), 240) { pagina() })
    }

    @Test fun macEscolhidoComMaiusculaEscolhidoPeloPainelBate() {
        // O painel guarda minúsculas (lerMacs); o roteador manda maiúsculas: precisam casar.
        val esc = Presenca.lerMacs("AA:BB:CC:00:00:01, lixo, aa:bb:cc:00:00:02")
        assertEquals(setOf(celularA, celularB), esc)
        assertNull(simular(esc, 120) { pagina("AA:BB:CC:00:00:01") })
    }

    @Test fun roteadorSomadoComOutraFonteEmCasaSegura() {
        // UniFi diz "ninguém" (false), Home Assistant diz "em casa" (true): uma basta para ficar.
        val alguem = Presenca.juntar(listOf(false, true, null))
        assertFalse(Presenca.decidirJunto(alguem, 0L, 60 * min, 99, true).desligar)
        // UniFi caiu (null) e a rede diz ninguém (false): vale o que respondeu.
        assertTrue(Presenca.decidirJunto(Presenca.juntar(listOf(null, null, false)), 0L, 15 * min, 99, true).desligar)
    }

    @Test fun comSomTocandoNaoApagaAteOTetoDaMidia() {
        // Ninguém em casa há 1 h, 60 min sem tecla, filme rodando: não apaga.
        assertFalse(Presenca.decidirJunto(false, 0L, 60 * min, 60, true, midiaTocando = true).desligar)
        assertFalse(Presenca.decidir(emptySet(), setOf(celularA), 0L, 60 * min, 179, true, midiaTocando = true).desligar)
        // Passou do teto (180 min sem tecla): apaga, como a rotina "desligar".
        assertTrue(Presenca.decidirJunto(false, 0L, 60 * min, 180, true, midiaTocando = true).desligar)
        // Sem som, continua valendo 15 min.
        assertTrue(Presenca.decidirJunto(false, 0L, 60 * min, 15, true, midiaTocando = false).desligar)
        assertEquals(15L, Presenca.semTeclaExigido(false))
        assertEquals(180L, Presenca.semTeclaExigido(true))
    }

    @Test fun homeAssistantSemSaberNaoEQuemSaiuDeCasa() {
        // HA reiniciou: os celulares ficam "unavailable"/"unknown". Não sei = nunca desliga.
        assertNull(Presenca.alguemPeloHa(listOf("unavailable", "unknown", null)))
        assertFalse(Presenca.decidirJunto(Presenca.juntar(listOf(null, Presenca.alguemPeloHa(listOf("unavailable")), null)), 0L, 60 * min, 99, true).desligar)
        // Quem respondeu continua valendo: em casa segura, fora (ou em outra zona do HA) conta como fora.
        assertEquals(true, Presenca.alguemPeloHa(listOf("unavailable", "home")))
        assertEquals(false, Presenca.alguemPeloHa(listOf("not_home", "Trabalho")))
    }
}
