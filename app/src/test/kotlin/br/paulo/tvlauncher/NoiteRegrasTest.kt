package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.ConsumoRede
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.alarm.ModoLeve
import br.paulo.tvlauncher.alarm.RecadoLink
import br.paulo.tvlauncher.alarm.SomNavegacao
import br.paulo.tvlauncher.alarm.TocandoAgora
import br.paulo.tvlauncher.family.Uso
import br.paulo.tvlauncher.network.Cenas
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras puras da 2ª leva de ideias (NoiteRegras.kt). */
class NoiteRegrasTest {
    private fun m(h: Int, min: Int = 0) = h * 60 + min

    // ---------------- hora de dormir

    @Test fun janelaQueViraAMeiaNoite() {
        val i = m(21); val f = m(6, 30)
        assertTrue(HoraDormir.dentro(m(21), i, f))        // começa na hora exata
        assertTrue(HoraDormir.dentro(m(23, 59), i, f))
        assertTrue(HoraDormir.dentro(m(0), i, f))
        assertTrue(HoraDormir.dentro(m(6, 29), i, f))
        assertFalse(HoraDormir.dentro(m(6, 30), i, f))    // termina na hora exata
        assertFalse(HoraDormir.dentro(m(12), i, f))
        assertFalse(HoraDormir.dentro(m(20, 59), i, f))
    }

    @Test fun janelaNoMesmoDiaEJanelaVazia() {
        assertTrue(HoraDormir.dentro(m(14), m(13), m(15)))
        assertFalse(HoraDormir.dentro(m(15), m(13), m(15)))
        assertFalse(HoraDormir.dentro(m(22), m(22), m(22)))   // início == fim = desligada
    }

    @Test fun deQueDiaEAHoraDeDormir() {
        val p = HoraDormir.Janela(m(21), m(6))
        val segue = List<HoraDormir.Janela?>(7) { null }
        assertNull(HoraDormir.diaDaJanela(4, m(20, 59), segue, p))
        assertEquals(0, HoraDormir.diaDaJanela(4, m(21), segue, p))
        assertEquals(-1, HoraDormir.diaDaJanela(5, m(0), segue, p))      // virou a meia-noite: ainda é a de ontem
        assertEquals(-1, HoraDormir.diaDaJanela(5, m(5, 59), segue, p))
        assertNull(HoraDormir.diaDaJanela(5, m(6), segue, p))
        assertEquals(0, HoraDormir.diaDaJanela(5, m(14), segue, HoraDormir.Janela(m(13), m(15))))
        // Sexta livre: a madrugada dela ainda é a de quinta, a noite não tem dona.
        val sexta = segue.toMutableList().also { it[5] = HoraDormir.Janela(0, 0) }
        assertEquals(-1, HoraDormir.diaDaJanela(5, m(3), sexta, p))
        assertNull(HoraDormir.diaDaJanela(5, m(22), sexta, p))
    }

    @Test fun oTempoAMaisValeSoNaqueleDiaEAteAHora() {
        val l = HoraDormir.Liberacao(20261224, 1_000L, 0L)
        assertTrue(HoraDormir.liberado(l, 20261224, 999L, 50L))
        assertFalse(HoraDormir.liberado(l, 20261224, 1_000L, 50L))
        assertFalse(HoraDormir.liberado(l, 20261225, 999L, 50L))
        assertFalse(HoraDormir.liberado(null, 20261224, 999L, 50L))
        // Dado dentro do horário: o relógio atrasado não estica, o tempo ligado manda.
        val dentro = l.copy(ateLigada = 80L)
        assertTrue(HoraDormir.liberado(dentro, 20261224, 500L, 79L))
        assertFalse(HoraDormir.liberado(dentro, 20261224, 500L, 80L))
        assertEquals(dentro, HoraDormir.lerLiberacao(HoraDormir.escreverLiberacao(dentro)))
        for (ruim in listOf(null, "", "x;1;2", "20261224", "20261224;x")) assertNull(ruim, HoraDormir.lerLiberacao(ruim))
    }

    @Test fun bloqueiaSoForaDaListaENoHorario() {
        val ok = setOf("com.netflix.ninja")
        assertTrue(HoraDormir.bloqueia(true, m(22), m(21), m(6), "com.google.android.youtube.tv", ok))
        assertFalse(HoraDormir.bloqueia(true, m(22), m(21), m(6), "com.netflix.ninja", ok))
        assertFalse(HoraDormir.bloqueia(false, m(22), m(21), m(6), "com.google.android.youtube.tv", ok))   // chave desligada
        assertFalse(HoraDormir.bloqueia(true, m(10), m(21), m(6), "com.google.android.youtube.tv", ok))     // fora do horário
        assertFalse(HoraDormir.bloqueia(true, m(22), m(21), m(6), null, ok))
        for (p in HoraDormir.ESSENCIAIS) assertFalse(p, HoraDormir.bloqueia(true, m(22), m(21), m(6), p, emptySet()))
    }

    @Test fun listaDeAppsDigitada() {
        assertEquals(setOf("com.netflix.ninja", "com.disney.disneyplus"),
            HoraDormir.lerPermitidos(" com.netflix.ninja,com.disney.disneyplus\ncom.netflix.ninja ; lixo ; 1abc.x ; ; a.b'c"))
        assertEquals(emptySet<String>(), HoraDormir.lerPermitidos(null))
    }

    @Test fun tetoDoVolume() {
        // 15 passos, teto 30% = 4 passos: de 3 pode subir para 4; de 4 não sobe.
        assertFalse(HoraDormir.passaDoTeto(3, 15, 30))
        assertTrue(HoraDormir.passaDoTeto(4, 15, 30))
        assertTrue(HoraDormir.passaDoTeto(0, 15, 0))
        assertFalse(HoraDormir.passaDoTeto(14, 15, 100))
        assertFalse(HoraDormir.passaDoTeto(5, 0, 30))      // aparelho sem passos: não mexe
        assertFalse(HoraDormir.passaDoTeto(14, 15, 250))   // teto acima de 100 vale 100
    }

    // ---------------- consumo

    @Test fun somaPorAppMaiorPrimeiro() {
        val nomes = mapOf(10100 to "Netflix", 10200 to "YouTube")
        val r = ConsumoRede.somar(listOf(
            ConsumoRede.Uso(10100, 500), ConsumoRede.Uso(10200, 300), ConsumoRede.Uso(10100, 700),
            ConsumoRede.Uso(10300, 50), ConsumoRede.Uso(10400, 0)), { nomes[it] })
        assertEquals(listOf("Netflix" to 1200L, "YouTube" to 300L, "uid 10300" to 50L), r.map { it.nome to it.bytes })
        assertEquals(1, ConsumoRede.somar(listOf(ConsumoRede.Uso(1, 5), ConsumoRede.Uso(2, 9)), { null }, limite = 1).size)
    }

    @Test fun textoDoTamanho() {
        assertEquals("0 B", ConsumoRede.texto(0))
        assertEquals("999 B", ConsumoRede.texto(999))
        assertEquals("950 KB", ConsumoRede.texto(950_400))
        assertEquals("12,3 MB", ConsumoRede.texto(12_340_000, java.util.Locale("pt", "BR")))
        assertEquals("12.3 MB", ConsumoRede.texto(12_340_000, java.util.Locale.US))
        assertEquals("1,25 GB", ConsumoRede.texto(1_250_000_000, java.util.Locale("pt", "BR")))
        // O que arredondaria para "1000,0 MB" já sai em GB.
        assertEquals("1,00 GB", ConsumoRede.texto(999_960_000, java.util.Locale("pt", "BR")))
        assertEquals("999,9 MB", ConsumoRede.texto(999_940_000, java.util.Locale("pt", "BR")))
    }

    // ---------------- tocando agora

    @Test fun escolheATocandoMaisRecente() {
        val a = TocandoAgora.Sessao("a", true, "Filme", 100)
        val b = TocandoAgora.Sessao("b", true, "Música", 200)
        val c = TocandoAgora.Sessao("c", false, "Pausado", 300)
        assertEquals("b", TocandoAgora.escolher(listOf(a, b, c))?.pacote)
        assertEquals("c", TocandoAgora.escolher(listOf(c, TocandoAgora.Sessao("d", false, "", 400)))?.pacote)
        assertNull(TocandoAgora.escolher(listOf(TocandoAgora.Sessao("d", false, " ", 400))))
        assertNull(TocandoAgora.escolher(emptyList()))
    }

    @Test fun posicaoDoTocandoAgoraParaOCelular() {   // cartão "Tocando agora" do celular, 15/12/2026
        // Tocando: anda o tempo passado desde a última atualização, na velocidade da sessão.
        assertEquals(70_000L, TocandoAgora.posicaoAgora(60_000, 1_000, 1f, true, 3_600_000, 11_000))
        assertEquals(80_000L, TocandoAgora.posicaoAgora(60_000, 1_000, 2f, true, 3_600_000, 11_000))
        // Pausada: fica onde parou, por mais tempo que passe.
        assertEquals(60_000L, TocandoAgora.posicaoAgora(60_000, 1_000, 1f, false, 3_600_000, 999_000))
        // Nunca passa da duração; sem duração (live) não tem teto.
        assertEquals(100_000L, TocandoAgora.posicaoAgora(95_000, 1_000, 1f, true, 100_000, 60_000))
        assertEquals(154_000L, TocandoAgora.posicaoAgora(95_000, 1_000, 1f, true, -1, 60_000))
        // Sem posição = -1 (o celular esconde a barra); relógio para trás não anda nem fica negativo.
        assertEquals(-1L, TocandoAgora.posicaoAgora(-1, 1_000, 1f, true, 100_000, 60_000))
        assertEquals(5_000L, TocandoAgora.posicaoAgora(5_000, 9_000, 1f, true, 100_000, 1_000))
        assertEquals(0L, TocandoAgora.posicaoAgora(5_000, 1_000, -1f, true, 100_000, 60_000))
    }

    @Test fun pilulaTocandoAgora() {   // ideia 75
        assertTrue(TocandoAgora.mostrarPilula("Round 6", true, -1))
        assertTrue(TocandoAgora.mostrarPilula("Round 6", false, 60_000))
        assertFalse(TocandoAgora.mostrarPilula("Round 6", false, TocandoAgora.PAUSADA_MAX_MS + 1))
        assertFalse(TocandoAgora.mostrarPilula("Round 6", false, -1))
        assertFalse(TocandoAgora.mostrarPilula(" ", true, 0))
        assertEquals("Queen", TocandoAgora.subtitulo(" Queen ", "Spotify"))
        assertEquals("Netflix", TocandoAgora.subtitulo("", "Netflix"))
        assertEquals("Um dois", TocandoAgora.tituloPilula(" Um\n dois "))
        val longo = TocandoAgora.tituloPilula("x".repeat(80))
        assertEquals(TocandoAgora.MAX_TITULO_PILULA, longo.length)
        assertTrue(longo.endsWith("…"))
    }

    // ---------------- recado por link

    @Test fun recadoNoFormatoTvOverlay() {
        val p = RecadoLink.ler("""{"title":"Casa","message":"Jantar pronto!","duration":15}""")!!
        assertEquals(RecadoLink.Pedido("Casa", "Jantar pronto!", 15), p)
        val q = RecadoLink.ler("""{"titulo":"Mãe","texto":"Desce","segundos":1}""")!!
        assertEquals(RecadoLink.Pedido("Mãe", "Desce", RecadoLink.MIN_SEGUNDOS), q)   // segundos presos no mínimo
        assertEquals(RecadoLink.MAX_SEGUNDOS, RecadoLink.ler("""{"message":"x","duration":99999}""")!!.segundos)
        assertEquals(10, RecadoLink.ler("""{"message":"x"}""")!!.segundos)
        // Só o título: vira o texto.
        assertEquals(RecadoLink.Pedido("", "Alerta", 10), RecadoLink.ler("""{"title":"Alerta"}"""))
    }

    @Test fun recadoInvalido() {
        assertNull(RecadoLink.ler(null))
        assertNull(RecadoLink.ler("não é json"))
        assertNull(RecadoLink.ler("{}"))
        assertNull(RecadoLink.ler("""{"message":"   "}"""))
    }

    @Test fun recadoComCamposNullNaoViraTextoNull() {
        assertNull(RecadoLink.ler("""{"title":null,"message":null}"""))
        assertEquals(RecadoLink.Pedido("", "Jantar pronto", 10), RecadoLink.ler("""{"title":null,"message":"Jantar pronto"}"""))
        assertEquals(RecadoLink.Pedido("", "Aviso", 10), RecadoLink.ler("""{"title":"Aviso","message":null}"""))
        // Emoji na posição 59-60 do título não pode partir par substituto.
        val t = RecadoLink.ler("""{"title":"${"a".repeat(59)}\uD83C\uDF89fim","message":"ok"}""")!!.titulo
        assertFalse(t.last().isHighSurrogate())
    }

    @Test fun tokenDoLink() {
        val t = Cenas.gerarToken()
        val guardado = Cenas.resumo(t)
        assertTrue(RecadoLink.confere(t, guardado))
        assertFalse(RecadoLink.confere(Cenas.gerarToken(), guardado))
        assertFalse(RecadoLink.confere(t, ""))                     // sem link gerado: nada passa
        assertFalse(RecadoLink.confere(t.uppercase(), guardado))   // formato estrito
        assertFalse(RecadoLink.confere("../$t", guardado))
    }

    // ---------------- modo leve

    @Test fun guardaEVoltaAsAnimacoes() {
        val texto = ModoLeve.guardar(mapOf("window_animation_scale" to 0.5f, "transition_animation_scale" to null))
        val o = JSONObject(texto)
        assertEquals(0.5, o.getDouble("window_animation_scale"), 1e-9)
        assertEquals(1.0, o.getDouble("transition_animation_scale"), 1e-9)   // não definido = padrão 1.0
        assertEquals(1.0, o.getDouble("animator_duration_scale"), 1e-9)
        val volta = ModoLeve.ler(texto)
        assertEquals(0.5f, volta["window_animation_scale"])
        assertEquals(1f, volta["animator_duration_scale"])
    }

    @Test fun textoEstragadoVoltaAoPadrao() {
        assertEquals(ModoLeve.CHAVES.associateWith { 1f }, ModoLeve.ler(null))
        assertEquals(ModoLeve.CHAVES.associateWith { 1f }, ModoLeve.ler("{lixo"))
        assertEquals(1f, ModoLeve.ler("""{"window_animation_scale":-3}""")["window_animation_scale"])
    }

    // ---------------- som de navegação

    @Test fun somDasTeclas() {
        assertEquals(SomNavegacao.Som.CIMA, SomNavegacao.som(19))
        assertEquals(SomNavegacao.Som.DIREITA, SomNavegacao.som(22))
        assertEquals(SomNavegacao.Som.CLIQUE, SomNavegacao.som(23))
        assertEquals(SomNavegacao.Som.CLIQUE, SomNavegacao.som(66))
        assertNull(SomNavegacao.som(4))    // VOLTAR
        assertNull(SomNavegacao.som(24))   // VOLUME +
    }

    // ---------------- hora de dormir por dia

    private val padrao = HoraDormir.Janela(21 * 60, 6 * 60 + 30)
    private val DOM = 0; private val SEX = 5; private val SAB = 6

    @Test fun semNadaPorDiaValeOPadraoTodoDia() {
        val dias = HoraDormir.lerDias(null)
        assertEquals(7, dias.size)
        for (d in 0 until 7) {
            assertTrue(HoraDormir.dentroNoDia(d, m(22), dias, padrao))
            assertTrue(HoraDormir.dentroNoDia(d, m(3), dias, padrao))       // sobra da noite anterior
            assertFalse(HoraDormir.dentroNoDia(d, m(6, 30), dias, padrao))
            assertFalse(HoraDormir.dentroNoDia(d, m(15), dias, padrao))
        }
    }

    @Test fun sextaMaisTardeViraAMeiaNoiteParaOSabado() {
        // Sexta e sábado: 23:00 até 09:00. O resto segue o padrão (21:00 até 06:30).
        val dias = MutableList<HoraDormir.Janela?>(7) { null }
        dias[SEX] = HoraDormir.Janela(m(23), m(9)); dias[SAB] = HoraDormir.Janela(m(23), m(9))
        assertTrue(HoraDormir.dentroNoDia(SEX - 1, m(22), dias, padrao))   // quinta 22h: padrão
        assertTrue(HoraDormir.dentroNoDia(SEX, m(5), dias, padrao))        // sexta 5h: sobra da quinta (até 6:30)
        assertFalse(HoraDormir.dentroNoDia(SEX, m(7), dias, padrao))       // sexta 7h: a quinta já acabou
        assertFalse(HoraDormir.dentroNoDia(SEX, m(22), dias, padrao))      // sexta 22h: livre até 23h
        assertTrue(HoraDormir.dentroNoDia(SEX, m(23), dias, padrao))
        assertTrue(HoraDormir.dentroNoDia(SAB, m(8, 59), dias, padrao))    // sábado 8:59: sobra da sexta
        assertFalse(HoraDormir.dentroNoDia(SAB, m(9), dias, padrao))
        assertTrue(HoraDormir.dentroNoDia(DOM, m(8), dias, padrao))        // domingo 8h: sobra do sábado
        assertTrue(HoraDormir.dentroNoDia(DOM, m(21), dias, padrao))       // domingo à noite volta ao padrão
        assertFalse(HoraDormir.dentroNoDia(1, m(7), dias, padrao))         // segunda 7h: a do domingo acabou 6:30
    }

    @Test fun diaLivreEJanelaNoMesmoDia() {
        val dias = MutableList<HoraDormir.Janela?>(7) { null }
        dias[SAB] = HoraDormir.Janela(m(0), m(0))                             // sábado livre
        assertTrue(HoraDormir.dentroNoDia(SAB, m(3), dias, padrao))          // mas a sobra da sexta vale
        assertFalse(HoraDormir.dentroNoDia(SAB, m(23), dias, padrao))
        assertFalse(HoraDormir.dentroNoDia(DOM, m(3), dias, padrao))         // sábado livre: nada sobra no domingo
        dias[DOM] = HoraDormir.Janela(m(13), m(15))                          // soneca de domingo
        assertTrue(HoraDormir.dentroNoDia(DOM, m(14), dias, padrao))
        assertFalse(HoraDormir.dentroNoDia(DOM, m(21), dias, padrao))
        assertFalse(HoraDormir.dentroNoDia(1, m(3), dias, padrao))           // janela do domingo não vira a noite
    }

    @Test fun guardaELeOsDias() {
        val dias = listOf(null, HoraDormir.Janela(1260, 390), null, null, null, HoraDormir.Janela(1380, 540), HoraDormir.Janela(0, 0))
        val texto = HoraDormir.escreverDias(dias)
        assertEquals(";1260-390;;;;1380-540;0-0", texto)
        assertEquals(dias, HoraDormir.lerDias(texto))
        // Estragado ou fora do relógio = segue o padrão; texto curto completa com null.
        assertEquals(listOf(null, null, HoraDormir.Janela(60, 120), null, null, null, null),
            HoraDormir.lerDias("abc;1440-10;60-120"))
        assertEquals(HoraDormir.Janela(5, 6), HoraDormir.doDia(-1, List(6) { null } + HoraDormir.Janela(5, 6), padrao))   // -1 = sábado
    }

    @Test fun linhaDoDescansoSoQuandoLigadaETocando() {
        assertNull(TocandoAgora.linhaDescanso(false, "Hey Jude", "Beatles", true))     // opção desligada (padrão)
        assertNull(TocandoAgora.linhaDescanso(true, "Hey Jude", "Beatles", false))     // pausada: a tela calma fica calma
        assertNull(TocandoAgora.linhaDescanso(true, "  ", "Beatles", true))            // sem título
        assertEquals("♪ Hey Jude · Beatles", TocandoAgora.linhaDescanso(true, "Hey Jude", "Beatles", true))
        assertEquals("♪ Rádio X", TocandoAgora.linhaDescanso(true, "Rádio X", "rádio x", true))   // subtítulo igual ao título some
        assertEquals("♪ Rádio X", TocandoAgora.linhaDescanso(true, "Rádio X", "", true))
    }

    /** Caça r25/r29: o ouvinte de notificações só sai quando nem a pílula, nem o Galeria, nem o descanso, nem a legenda o usam. */
    @Test fun ouvinteSoSaiQuandoNinguemUsa() {
        assertFalse(TocandoAgora.ouvinteNecessario(tocandoAgora = false, protetorGaleria = false, descansoTocando = false, telasTocando = false))
        assertTrue(TocandoAgora.ouvinteNecessario(tocandoAgora = false, protetorGaleria = false, descansoTocando = true, telasTocando = false))
        assertTrue(TocandoAgora.ouvinteNecessario(tocandoAgora = true, protetorGaleria = false, descansoTocando = false, telasTocando = false))
        assertTrue(TocandoAgora.ouvinteNecessario(tocandoAgora = false, protetorGaleria = true, descansoTocando = false, telasTocando = false))
        // Caça r29: a legenda das telas de lista também usa o ouvinte.
        assertTrue(TocandoAgora.ouvinteNecessario(tocandoAgora = false, protetorGaleria = false, descansoTocando = false, telasTocando = true))
    }

    /**
     * Caça r25: a linha do descanso lia o paraHome (nulo sem a chave da pílula da HOME, desligada por padrão) e perguntava
     * a cada 20 s, com a capa pelo binder. Agora: paraDescanso, pelo Vigia, e a opção liga o ouvinte.
     */
    @Test fun linhaDoDescansoNaoDependeDaPilulaNemPergunta() {
        val src = CodeSource.file("SleepingHome.kt").readText() + CodeSource.file("SleepingLayout.kt").readText()
        assertTrue(src.contains("TocandoAgoraTv.paraDescanso(ctx)"))
        assertFalse(src.contains("TocandoAgoraTv.paraHome("))
        assertTrue(src.contains("Vigia(ctx, exigeChave = false)"))
        assertFalse(src.contains("TOCANDO_MS"))
        val cfg = CodeSource.file("ConfigPowerTab.kt").readText()
        assertTrue(cfg.contains("TocandoAgoraTv.ajustar(app, true)"))
    }
}
