package br.paulo.tvlauncher

import br.paulo.tvlauncher.family.TentativasPin
import br.paulo.tvlauncher.family.TentativasPin.Agora
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** player-11: erros do PIN guardados, com bloqueio crescente. */
class TentativasPinTest {
    private val t0 = 1_000_000_000L
    private val dia = 24 * 3_600_000L

    /** Agora no boot [boot], [ms] depois do início do teste: hora da TV e elapsedRealtime andando juntos. */
    private fun em(ms: Long, boot: Int = 3) = Agora(t0 + ms, 500_000L + ms, boot)

    @Test fun cincoErrosBloqueiamECresce() {
        var e = TentativasPin.Estado()
        repeat(4) { e = TentativasPin.errou(e, em(0)) }
        assertEquals(0L, TentativasPin.espera(e, em(0)))
        e = TentativasPin.errou(e, em(0))
        assertEquals(60_000L, TentativasPin.espera(e, em(0)))
        e = TentativasPin.errou(e, em(60_000))
        assertEquals(120_000L, TentativasPin.espera(e, em(60_000)))
        repeat(20) { e = TentativasPin.errou(e, em(60_000)) }
        assertEquals(TentativasPin.ESPERA_MAX_MS, TentativasPin.espera(e, em(60_000)))   // teto de 1 h
    }

    @Test fun acertoEDiaSemErroZeram() {
        var e = TentativasPin.Estado()
        repeat(6) { e = TentativasPin.errou(e, em(0)) }
        assertEquals(TentativasPin.Estado(), TentativasPin.acertou())
        assertEquals(0L, TentativasPin.espera(e, em(TentativasPin.ESQUECER_MS + 1)))
        assertEquals(1, TentativasPin.errou(e, em(TentativasPin.ESQUECER_MS + 1)).erros)
    }

    @Test fun relogioQueVoltouNaoPrendeParaSempre() {
        var e = TentativasPin.Estado()
        repeat(15) { e = TentativasPin.errou(e, em(0)) }
        // A hora da TV voltou 10 dias: a espera anda pelo elapsedRealtime, não por ela.
        assertTrue(TentativasPin.espera(e, Agora(t0 - 10 * dia, 500_000L, 3)) <= TentativasPin.ESPERA_MAX_MS)
        assertEquals(1, TentativasPin.minutos(10_000))
        assertEquals(2, TentativasPin.minutos(61_000))
    }

    /** Revisão de 02/12/2026: o PIN da família passa, mas não zera os erros feitos contra o PIN dos pais. */
    @Test fun pinDaFamiliaNaoZeraOsErrosDoPinDosPais() {
        var e = TentativasPin.Estado()
        repeat(4) { e = TentativasPin.conferido(e, em(0), pinDosPais = false, pinDaFamilia = false) }
        val antes = e
        e = TentativasPin.conferido(e, em(1_000), pinDosPais = false, pinDaFamilia = true)
        assertEquals(antes, e)
        e = TentativasPin.conferido(e, em(2_000), pinDosPais = false, pinDaFamilia = false)
        assertEquals(5, e.erros)
        assertEquals(60_000L, TentativasPin.espera(e, em(2_000)))   // o 5º erro bloqueia mesmo com o acerto da família no meio
        assertEquals(TentativasPin.Estado(), TentativasPin.conferido(e, em(70_000), pinDosPais = true, pinDaFamilia = false))
    }

    /** Revisão de 02/12/2026: adiantar a data (sem Device Owner) não acaba a espera nem faz esquecer os erros. */
    @Test fun dataAdiantadaNaoContaComoTempo() {
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 5) { e = TentativasPin.errou(e, em(0)) }   // 32 min de espera
        val pulo = Agora(t0 + 3 * dia, 500_000L + 10_000L, 3)   // 10 s depois, com a data 3 dias à frente
        assertEquals(32 * 60_000L - 10_000L, TentativasPin.espera(e, pulo))
        assertEquals(e.erros + 1, TentativasPin.errou(e, pulo).erros)   // nem esquece os erros
        // O tempo de verdade (elapsedRealtime) acaba a espera, com a data para trás ou para frente.
        assertEquals(0L, TentativasPin.espera(e, Agora(t0 - dia, 500_000L + 32 * 60_000L, 3)))
    }

    /** Depois de reiniciar a TV: a espera ativa recomeça inteira do boot e o dia sem errar volta a contar do boot. */
    @Test fun reiniciarRecomecaAEsperaDoBoot() {
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 1) { e = TentativasPin.errou(e, em(0)) }   // 2 min
        // Pela conta de boots (o elapsedRealtime de agora já passou da marca) e pelo elapsedRealtime que voltou.
        for (depois in listOf(Agora(t0 + 2 * dia, 600_000L, 4), Agora(t0 + 2 * dia, 30_000L, 0), Agora(t0 + 2 * dia, 30_000L, 3))) {
            assertEquals(120_000L - depois.elapsed.coerceAtMost(120_000L), TentativasPin.espera(e, depois))
            assertEquals(e.erros + 1, TentativasPin.errou(e, depois).erros)   // a data 2 dias à frente não faz esquecer
        }
        val logoDepois = Agora(t0 + 2 * dia, 30_000L, 4)
        assertEquals(90_000L, TentativasPin.espera(e, logoDepois))
        // No boot novo, 24 h de elapsedRealtime sem errar esquecem.
        assertEquals(1, TentativasPin.errou(e, Agora(t0 + 3 * dia, TentativasPin.ESQUECER_MS + 1, 4)).erros)
        // Errou de novo depois do boot: o estado novo é deste boot.
        val novo = TentativasPin.errou(e, logoDepois)
        assertEquals(4, novo.boot)
        assertEquals(30_000L, novo.elapsedErro)
        assertEquals(240_000L, TentativasPin.espera(novo, logoDepois))
    }

    /**
     * Revisão de 02/12/2026: TV desligada da tomada toda noite. O tempo desligada conta para esquecer (pela hora da TV,
     * plausível), e o estado normalizado gravado (PinCounter.current) leva isso adiante: antes o dia sem errar recomeçava
     * do boot a cada noite e os erros nunca eram esquecidos.
     */
    @Test fun desligadaDeNoiteContaParaEsquecer() {
        val h = 3_600_000L
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 1) { e = TentativasPin.errou(e, em(0)) }   // 20 h do dia 1, boot 3
        // Religou 11 h depois (07 h do dia 2), boot 4: as 11 h contam.
        val manha = Agora(t0 + 11 * h, 60_000L, 4)
        val n = TentativasPin.aGravar(e, manha)!!
        assertEquals(4, n.boot)
        assertEquals(60_000L - 11 * h, n.elapsedErro)
        // A espera de 2 min ainda ativa quando foi visto por último (no erro) recomeça do boot.
        assertEquals(60_000L, TentativasPin.espera(n, manha))
        // 13 h depois de religar (24 h depois do erro): esqueceu, com o estado gravado.
        assertEquals(1, TentativasPin.errou(n, Agora(t0 + 24 * h + 1, 60_000L + 13 * h + 1, 4)).erros)
        assertEquals(7, TentativasPin.errou(n, Agora(t0 + 23 * h, 60_000L + 12 * h, 4)).erros)
        // Duas noites: visto às 9 h do dia 2, ligada até a meia-noite, religada às 7 h do dia 3 (22 h depois do visto).
        // O crédito da hora da TV soma no máximo 16 h desde o erro (11 h já foram na primeira noite, sobram 5 h): 13 h +
        // 5 h, e o resto (6 h) com a TV ligada (revisão de 02/12/2026; antes eram 16 h por reinício e esquecia na hora).
        val nove = TentativasPin.normalizar(n, Agora(t0 + 13 * h, 60_000L + 2 * h, 4))
        val tres = TentativasPin.normalizar(nove, Agora(t0 + 35 * h, 60_000L, 5))
        assertEquals(6, tres.erros)
        assertEquals(TentativasPin.DESLIGADA_MAX_MS, tres.credito)
        assertEquals(18 * h + 120_000L, 60_000L - tres.elapsedErro)
        assertEquals(6, TentativasPin.normalizar(tres, Agora(t0 + 41 * h, 6 * h - 60_000L, 5)).erros)
        assertEquals(TentativasPin.Estado(), TentativasPin.normalizar(tres, Agora(t0 + 41 * h, 6 * h - 60_000L + 1, 5)))
    }

    /**
     * Revisão de 02/12/2026 (o buraco da quarta passada): o teto do crédito da hora da TV é por sequência de erros, não
     * por reinício. Com 4 erros (sem espera) ou 5 (espera de 1 min, cumprida no primeiro boot), N reinícios seguidos,
     * cada um com a data 16 h à frente e 1 min ligada, não esquecem os erros: o crédito para em 16 h e o resto (8 h
     * menos o tempo ligado) tem de passar em elapsedRealtime. Antes, dois reinícios somavam 32 h e esqueciam.
     */
    @Test fun creditoDaHoraDaTvTemTetoPorSequenciaDeErros() {
        val h = 3_600_000L
        val umMin = 60_000L
        for (erros in listOf(TentativasPin.ERROS_LIVRES - 1, TentativasPin.ERROS_LIVRES)) {
            for (reinicios in 2..5) {
                var e = TentativasPin.Estado()
                repeat(erros) { e = TentativasPin.errou(e, em(0)) }
                var agora = em(0)
                for (i in 1..reinicios) {
                    agora = Agora(t0 + i * 16 * h, umMin, 3 + i)
                    e = TentativasPin.normalizar(e, agora)
                    assertEquals("$erros erros, reinício $i", erros, e.erros)
                    assertTrue(e.credito <= TentativasPin.DESLIGADA_MAX_MS)
                    assertEquals(erros + 1, TentativasPin.errou(e, agora).erros)
                }
                assertEquals(TentativasPin.DESLIGADA_MAX_MS, e.credito)
                // Do erro até agora: 16 h de crédito mais 1 min ligada por reinício.
                assertEquals(16 * h + reinicios * umMin, agora.elapsed - e.elapsedErro)
                // Mais reinícios com a data ainda mais à frente não dão mais nada.
                val outro = Agora(t0 + 100 * dia, umMin, 3 + reinicios + 1)
                assertEquals(16 * h + (reinicios + 1) * umMin, outro.elapsed - TentativasPin.normalizar(e, outro).elapsedErro)
                // No último boot, esquece só quando o tempo ligado completa o dia (8 h menos o que já ficou ligada).
                val falta = TentativasPin.ESQUECER_MS - TentativasPin.DESLIGADA_MAX_MS - reinicios * umMin
                val quase = Agora(t0 + 200 * dia, umMin + falta, 3 + reinicios)
                assertEquals(erros, TentativasPin.normalizar(e, quase).erros)
                assertEquals(erros + 1, TentativasPin.errou(e, quase).erros)
                assertEquals(TentativasPin.Estado(), TentativasPin.normalizar(e, quase.copy(elapsed = quase.elapsed + 1)))
            }
        }
    }

    /** Errar de novo zera o crédito: a sequência nova tem as suas 16 h (a TV desligada de noite continua esquecendo). */
    @Test fun errarDeNovoZeraOCredito() {
        val h = 3_600_000L
        var e = TentativasPin.Estado()
        repeat(4) { e = TentativasPin.errou(e, em(0)) }
        e = TentativasPin.normalizar(e, Agora(t0 + 16 * h, 60_000L, 4))
        assertEquals(16 * h - 60_000L, e.credito)
        e = TentativasPin.errou(e, Agora(t0 + 16 * h, 60_000L, 4))
        assertEquals(0L, e.credito)
        // Desligada 12 h depois do erro: as 12 h contam inteiras.
        val manha = Agora(t0 + 28 * h, 60_000L, 5)
        val n = TentativasPin.normalizar(e, manha)
        assertEquals(12 * h, 60_000L - n.elapsedErro)
        // O crédito gravado nunca passa do teto, nem vindo estragado da preferência.
        assertEquals(TentativasPin.DESLIGADA_MAX_MS,
            TentativasPin.normalizar(e.copy(credito = Long.MAX_VALUE), manha).credito)
        assertEquals(12 * h, 60_000L - TentativasPin.normalizar(e.copy(credito = -5 * h), manha).elapsedErro)
    }

    /**
     * Revisão de 02/12/2026: quantos PINs dá para chutar por dia sem Device Owner, reiniciando e adiantando a data 16 h
     * (1 min por reinício, 5 s por chute), em 7 dias de tempo de verdade. Rajadas de k chutes e depois esperar esquecer
     * (com um reinício ou um por minuto), ou chutar sempre que a espera deixa. Antes do teto por sequência eram umas
     * 1700 por dia (dois reinícios esqueciam os erros); agora o teto é o das esperas (1 h) mais 5 livres por rodada.
     */
    @Test fun ataqueComReiniciosTemTeto() {
        val dias = 7
        var pior = 0
        for (k in listOf(1, 2, 3, 4, 5, 6, 8, 10, 11, 12, 15, 20, Int.MAX_VALUE))
            for (reiniciarSempre in listOf(false, true)) pior = maxOf(pior, ataque(k, reiniciarSempre, dias * dia))
        val porDia = pior.toDouble() / dias
        assertTrue("chutes por dia: $porDia", porDia <= 35.0)
    }

    /** Chuta até [k] vezes quando a espera deixa; depois espera esquecer os erros, reiniciando com a data 16 h à frente. */
    private fun ataque(k: Int, reiniciarSempre: Boolean, fim: Long): Int {
        val h = 3_600_000L
        var real = 0L; var inicioBoot = -500_000L; var boot = 3; var data = 0L
        fun agora() = Agora(t0 + real + data, real - inicioBoot, boot)
        fun reiniciar() { inicioBoot = real; real += 60_000L; boot++; data += 16 * h }
        var e = TentativasPin.Estado()
        var chutes = 0; var rajada = 0; var reiniciou = false
        while (real < fim) {
            e = TentativasPin.normalizar(e, agora())   // uma caixa de PIN aberta: o estado normalizado fica gravado
            if (rajada < k) {
                if (TentativasPin.espera(e, agora()) == 0L) { e = TentativasPin.errou(e, agora()); chutes++; rajada++; real += 5_000L }
                else if (reiniciarSempre) reiniciar() else real += 60_000L
                continue
            }
            if (e.erros == 0) { rajada = 0; reiniciou = false; continue }
            if (!reiniciou || reiniciarSempre) { reiniciar(); reiniciou = true } else real += 60_000L
        }
        return chutes
    }

    /** Depois de reiniciar, a hora da TV nunca encurta a espera ativa, e a hora para trás não conta tempo desligada. */
    @Test fun horaDaTvNaoEncurtaEsperaDepoisDeReiniciar() {
        val h = 3_600_000L
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 5) { e = TentativasPin.errou(e, em(0)) }   // 32 min
        // Religou com a data 10 h à frente: a espera recomeça do boot com o que faltava (32 min), não acaba.
        val depois = Agora(t0 + 10 * h, 5_000L, 4)
        val n = TentativasPin.normalizar(e, depois)
        assertEquals(32 * 60_000L - 5_000L, TentativasPin.espera(n, depois))
        assertEquals(32 * 60_000L - 5_000L, TentativasPin.espera(e, depois))
        // Visto 10 min depois do erro, no mesmo boot: faltavam 22 min, e é isso que recomeça do boot.
        val visto = TentativasPin.normalizar(e, em(10 * 60_000L))
        assertEquals(22 * 60_000L - 5_000L, TentativasPin.espera(visto, Agora(t0 + 10 * h, 5_000L, 4)))
        // Hora para trás: conta só o tempo desde o boot.
        val atras = TentativasPin.normalizar(e, Agora(t0 - 5 * h, 5_000L, 4))
        assertEquals(0L, atras.elapsedErro)
        // Reiniciou de novo sem a conta de boots (elapsedRealtime voltou): o que já contava continua contando.
        val n2 = TentativasPin.normalizar(n, Agora(t0 + 10 * h + 10_000L, 15_000L, 4))
        val outra = TentativasPin.normalizar(n2, Agora(t0 + 11 * h, 1_000L, 0))
        assertEquals(11 * h, 1_000L - outra.elapsedErro)   // erro às t0, agora t0 + 11 h
        // Faltavam 32 min menos os 15 s do boot 4 quando visto por último: isso recomeça do boot novo.
        assertEquals(32 * 60_000L - 15_000L - 1_000L, TentativasPin.espera(outra, Agora(t0 + 11 * h, 1_000L, 0)))
    }

    /**
     * Preferência gravada por uma versão anterior (só a hora da TV): revisão de 02/12/2026, conservador, como se o
     * último erro fosse agora (a hora da TV não encurta a espera), salvo erro de mais de um dia antes. PinCounter grava
     * a conversão.
     */
    @Test fun estadoAntigoViraFormatoNovo() {
        val antigo = TentativasPin.Estado(erros = 6, bloqueadoAte = t0 + 120_000L, ultimoErro = t0)
        assertEquals(TentativasPin.SEM_ELAPSED, antigo.elapsedErro)
        assertEquals(120_000L, TentativasPin.espera(antigo, em(0)))
        assertEquals(120_000L, TentativasPin.espera(antigo.copy(bloqueadoAte = t0 + 10 * dia), em(0)))
        assertEquals(120_000L, TentativasPin.espera(antigo.copy(bloqueadoAte = t0 - dia), em(0)))   // a data não encurta
        assertEquals(7, TentativasPin.errou(antigo, em(1_000)).erros)
        // Um dia depois do "ultimo" pela hora da TV: a conversão esquece (erro velho de antes de atualizar).
        assertEquals(1, TentativasPin.errou(antigo, em(TentativasPin.ESQUECER_MS + 1)).erros)
        val conv = TentativasPin.aGravar(antigo, em(0))!!
        assertEquals(500_000L, conv.elapsedErro)
        assertEquals(3, conv.boot)
        assertEquals(60_000L, TentativasPin.espera(conv, em(60_000)))
        assertEquals(1, TentativasPin.errou(conv, em(TentativasPin.ESQUECER_MS + 1)).erros)
        // O erro seguinte já grava o formato novo (elapsedRealtime e boot).
        val novo = TentativasPin.errou(antigo, em(1_000))
        assertEquals(501_000L, novo.elapsedErro)
        assertEquals(3, novo.boot)
        // Nada a gravar quando não há erros.
        assertEquals(null, TentativasPin.aGravar(TentativasPin.Estado(), em(0)))
    }

    /**
     * Revisão de 02/12/2026: estado antigo com o último erro de semanas atrás (os pais nunca acertaram depois) não
     * bloqueia os pais depois de atualizar; com "ultimo" recente ou no futuro (hora para trás), continua conservador.
     */
    @Test fun estadoAntigoDeSemanasAtrasEsquece() {
        val antigo = TentativasPin.Estado(erros = 11, bloqueadoAte = t0 + 3_600_000L, ultimoErro = t0)
        val semanas = em(21 * dia)
        assertEquals(TentativasPin.Estado(), TentativasPin.normalizar(antigo, semanas))
        assertEquals(0L, TentativasPin.espera(antigo, semanas))
        assertEquals(TentativasPin.Estado(), TentativasPin.aGravar(antigo, semanas))
        // Exatamente um dia ainda não esquece.
        assertEquals(TentativasPin.ESPERA_MAX_MS, TentativasPin.espera(antigo, em(TentativasPin.ESQUECER_MS)))
        // "ultimo" no futuro (a hora da TV voltou): conservador, a espera inteira.
        assertEquals(TentativasPin.ESPERA_MAX_MS, TentativasPin.espera(antigo, Agora(t0 - 21 * dia, 500_000L, 3)))
    }

    /**
     * Revisão de 02/12/2026: reinícios seguidos, cada um com a data 16 h à frente e uma caixa de PIN aberta (o estado
     * normalizado fica gravado), não somam crédito da hora da TV até esquecer: a espera de 32 ou 60 min continua e os
     * erros ficam. Antes, o segundo reinício já zerava um bloqueio de 1 h junto com os erros.
     */
    @Test fun reiniciosSeguidosComDataAdiantadaNaoZeramAEspera() {
        val h = 3_600_000L
        val umMin = 60_000L
        for ((erros, espera) in listOf(TentativasPin.ERROS_LIVRES + 5 to 32 * umMin, TentativasPin.ERROS_LIVRES + 6 to 60 * umMin)) {
            for (reinicios in 2..3) {
                var e = TentativasPin.Estado()
                repeat(erros) { e = TentativasPin.errou(e, em(0)) }
                assertEquals(espera, TentativasPin.espera(e, em(0)))
                for (i in 1..reinicios) {
                    // Religou com a data i * 16 h à frente; 1 min ligada e a caixa de PIN abre.
                    val agora = Agora(t0 + i * 16 * h, umMin, 3 + i)
                    e = TentativasPin.normalizar(e, agora)
                    assertEquals(erros, e.erros)
                    assertEquals(espera - i * umMin, TentativasPin.espera(e, agora))
                    assertEquals(erros + 1, TentativasPin.errou(e, agora).erros)
                }
                // No último boot, até a espera acabar em tempo de verdade os erros ficam.
                val faltava = espera - reinicios * umMin
                val quase = Agora(t0 + reinicios * 16 * h + faltava, umMin + faltava - 1_000L, 3 + reinicios)
                assertEquals(1_000L, TentativasPin.espera(e, quase))
                assertEquals(erros, TentativasPin.normalizar(e, quase).erros)
            }
        }
    }

    /** Revisão de 02/12/2026: a leitura comum (mesmo boot) só muda a última vez visto; PinCounter grava só isso. */
    @Test fun leituraComumSoMudaOVisto() {
        var e = TentativasPin.Estado()
        repeat(TentativasPin.ERROS_LIVRES + 1) { e = TentativasPin.errou(e, em(0)) }
        val lido = TentativasPin.aGravar(e, em(10_000))!!
        assertTrue(TentativasPin.soVisto(e, lido))
        // Reinício (espera e tempo desligada mudam) e esquecimento gravam o estado inteiro.
        assertTrue(!TentativasPin.soVisto(e, TentativasPin.aGravar(e, Agora(t0 + 3_600_000L, 5_000L, 4))!!))
        assertTrue(!TentativasPin.soVisto(e, TentativasPin.aGravar(e, em(TentativasPin.ESQUECER_MS + 1))!!))
        // Conversão do formato antigo também.
        val antigo = TentativasPin.Estado(erros = 6, ultimoErro = t0)
        assertTrue(!TentativasPin.soVisto(antigo, TentativasPin.aGravar(antigo, em(0))!!))
        assertTrue(!TentativasPin.soVisto(e, e))
    }
}
