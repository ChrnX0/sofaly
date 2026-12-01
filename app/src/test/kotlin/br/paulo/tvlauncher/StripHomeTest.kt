package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.CruzLogica.Categoria
import br.paulo.tvlauncher.home.CruzLogica.Tecla
import br.paulo.tvlauncher.home.StripHome
import br.paulo.tvlauncher.home.StripBackground.Choice
import br.paulo.tvlauncher.home.StripBackground.Held
import br.paulo.tvlauncher.home.StripBackground.MemoryHoldStore
import br.paulo.tvlauncher.home.StripBackground.Reading
import br.paulo.tvlauncher.home.StripBackground.SceneHold
import br.paulo.tvlauncher.home.StripBackground.SceneInput
import br.paulo.tvlauncher.weather.WeatherScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Barra única (24/11/2026): teclas, janela de cards, descrição viva e o padrão que o Paulo escolheu. */
class StripHomeTest {
    @Test fun teclas() {
        assertEquals("◀ volta um app", StripHome.Passo(Tecla.CIMA), StripHome.passo(Tecla.ESQUERDA, 1, 2))
        assertNull("◀ no 1º app para (borda)", StripHome.passo(Tecla.ESQUERDA, 1, 0).tecla)
        assertEquals("▶ anda um app", StripHome.Passo(Tecla.BAIXO), StripHome.passo(Tecla.DIREITA, 1, 0))
        assertEquals("▲ mundo de cima", StripHome.Passo(Tecla.ESQUERDA), StripHome.passo(Tecla.CIMA, 2, 0))
        assertTrue("▲ no 1º mundo sobe para a Ilha", StripHome.passo(Tecla.CIMA, 0, 3).subirTopo)
        assertEquals("▼ mundo de baixo", StripHome.Passo(Tecla.DIREITA), StripHome.passo(Tecla.BAIXO, 0, 0))
        assertEquals(StripHome.Passo(Tecla.OK), StripHome.passo(Tecla.OK, 1, 1))
        assertEquals(StripHome.Passo(Tecla.HOME), StripHome.passo(Tecla.HOME, 3, 1))
    }

    @Test fun padraoDoPaulo() {
        val o = StripHome.DEFAULT
        assertEquals(StripHome.Desc.LIVE, o.desc)
        assertEquals(StripHome.Format.WIDE, o.format)
        assertEquals(StripHome.Size.SMALL, o.size)
        assertEquals(StripHome.Gap.WIDE, o.gap)
        assertEquals(StripHome.Corners.ROUND, o.corners)
        assertEquals(false, o.glass)
        assertEquals(false, o.name)
        // Pele do Projectivy (28/11/2026): no vidro escuro 16:9, o card, o vão, os cantos e o zoom são os das Fileiras.
        assertEquals(true, o.pele)
        assertEquals("card das Fileiras = 128 x 72 dp", 128f to 72f, o.cardW to o.cardH)
        assertEquals(8f, o.vao)
        assertEquals(8f, o.raio)
        assertEquals(1.3f, o.zoomFoco)
        val sem = o.copy(own = StripHome.Own.WHITE)
        assertEquals("fora da pele, 16:9 pequeno = 104 x 59 dp", 104f to 59f, sem.cardW to sem.cardH)
        assertEquals(30f, sem.vao)
    }

    @Test fun janela() {
        val l = List(20) { 104f }
        // 840 dp com vão 30: cabem 6 (6*104 + 5*30 = 774)
        assertEquals(0 to 6, StripHome.janela(0, l, 30f, 840f))
        assertEquals("o escolhido no fim da janela ainda mostra um depois", 0 to 6, StripHome.janela(4, l, 30f, 840f))
        assertEquals(1 to 6, StripHome.janela(5, l, 30f, 840f))
        assertEquals("no último, a janela encosta no fim", 14 to 6, StripHome.janela(19, l, 30f, 840f))
        assertEquals("poucos apps", 0 to 3, StripHome.janela(2, List(3) { 104f }, 30f, 840f))
        assertEquals(0 to 0, StripHome.janela(0, emptyList(), 30f, 840f))
    }

    @Test fun descricaoViva() {
        fun i(id: String, nome: String = id, sub: String = "", s: CruzLogica.Situacao? = null) = StripHome.Itens(id, nome, sub, s)
        assertEquals("**No ar** Jornal · faltam 20 min", StripHome.viva(Categoria.ASSISTIR,
            listOf(i("series"), i("tv", s = CruzLogica.Situacao("No ar", "Jornal · faltam 20 min", "tv")))) { "$it apps" })
        assertNull("sem nada agora: frase fixa", StripHome.viva(Categoria.ASSISTIR, listOf(i("series"))) { "$it apps" })
        assertEquals("Próximo às 6:30 · 24°", StripHome.viva(Categoria.FERRAMENTAS,
            listOf(i("t:despertador", sub = "Próximo às 6:30"), i("t:clima", sub = "24°\nPrevisão"))) { "$it apps" })
        assertEquals("3 apps", StripHome.viva(Categoria.APLICATIVOS, listOf(i("app:a"), i("app:b"), i("app:c"), i("c:x"))) { "$it apps" })
        assertNull("Jogar sem jogo em andamento: frase fixa", StripHome.viva(Categoria.JOGAR, listOf(i("app:retro", "RetroArch", "Emulador"))) { "$it apps" })
        assertEquals("**Parou em** 1981 - O Mundo Está Sendo Reprogramado? Dr. Alex", StripHome.viva(Categoria.OUVIR,
            listOf(i("podcasts", s = CruzLogica.Situacao("Parou em", "1981 - O MUNDO ESTÁ SENDO REPROGRAMADO? DR. ALEX", "podcasts")))) { "$it apps" })
        assertEquals("palavras pequenas no meio ficam minúsculas", "Dr. Alex Alves e Thiago Lima de Novo", StripHome.semGritar("DR. ALEX ALVES E THIAGO LIMA DE NOVO"))
        assertEquals("depois de separador abre frase", "Rádio - O Fim da Noite", StripHome.semGritar("RÁDIO - O FIM DA NOITE"))
        assertEquals("normal passa igual", "Jornal Nacional · TV Globo", StripHome.semGritar("Jornal Nacional · TV Globo"))
        assertEquals("só o trecho que grita", "Oração do Dia Nada Faltando | Pastora Ana", StripHome.semGritar("ORAÇÃO DO DIA NADA FALTANDO | Pastora Ana"))
        assertEquals("sigla curta fica", "Jogo da NBA ao vivo", StripHome.semGritar("Jogo da NBA ao vivo"))
        assertEquals(listOf("No ar" to true, " Jornal" to false), StripHome.partes("**No ar** Jornal"))
    }

    @Test fun fundoDaBarra() {
        val B = br.paulo.tvlauncher.home.StripBackground
        assertEquals("nunca escolhido: Vale (Paulo, 24/11/2026)", Choice.VALE, B.resolve(-1))
        assertEquals(Choice.NOITE, B.resolve(2))
        assertEquals(Choice.THEME, B.resolve(3))
        assertEquals("novo fundo agora gira só entre as fotos", Choice.VALE, B.nextPhoto(Choice.NOITE))
    }

    /** "Com o tempo" (plano "Clima", PR 4, 01/12/2026): índice novo no fim, rótulos e a foto do clima salvo. */
    @Test fun fundoComOTempo() {
        val B = br.paulo.tvlauncher.home.StripBackground
        assertEquals("o índice 4 é \"Com o tempo\" (os 0-3 gravados continuam valendo)", Choice.WEATHER, B.resolve(4))
        assertEquals("índice desconhecido (versão mais nova) cai no Vale", Choice.VALE, B.resolve(99))
        for (c in Choice.entries) assertTrue("novo fundo agora só dá foto ($c)", B.nextPhoto(c) in setOf(Choice.VALE, Choice.SERRA, Choice.NOITE))
        assertEquals("o Ajuste fino lista todas as escolhas", Choice.entries.size, B.rotulos.size)
        assertEquals("cada escolha com rótulo próprio", Choice.entries.size, B.rotulos.toSet().size)
        assertEquals(listOf(Choice.VALE, Choice.SERRA, Choice.NOITE), (0..2).map { B.photo(it) })
        // O dia e a noite saem do nascer e pôr no fuso padrão: fixa UTC (lugar 0°/0°, equinócio).
        val antes = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            val meioDia = java.time.Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
            val meiaNoite = java.time.Instant.parse("2026-03-20T00:00:00Z").toEpochMilli()
            fun foto(codigo: Int, chovendo: Boolean, agora: Long, em: Long = agora - 60_000L) =
                B.photoFromSaved(codigo, chovendo, true, 0.0, 0.0, em, agora)
            assertEquals("sem clima salvo: Vale", Choice.VALE, foto(-1, false, meioDia))
            assertEquals("dia limpo: Vale", Choice.VALE, foto(0, false, meioDia))
            assertEquals("chuva de dia: Serra", Choice.SERRA, foto(61, true, meioDia))
            assertEquals("nublado de dia: Serra", Choice.SERRA, foto(3, false, meioDia))
            assertEquals("noite (mesmo com chuva): Noite", Choice.NOITE, foto(61, true, meiaNoite))
            assertEquals("clima com mais de 3 h: Vale", Choice.VALE, foto(61, true, meioDia, em = meioDia - B.CLIMA_VALE_MS - 1))
            assertEquals("clima de 3 h ainda vale", Choice.SERRA, foto(61, true, meioDia, em = meioDia - B.CLIMA_VALE_MS))
            assertEquals("sem clima, de noite: o sol decide (Noite)", Choice.NOITE, foto(-1, false, meiaNoite))
            assertEquals("clima velho, de noite: Noite", Choice.NOITE, foto(0, false, meiaNoite, em = meiaNoite - B.CLIMA_VALE_MS - 1))
            // A cena da TV (revisões do #825 e do #827): uma espera só para HOME, descanso, vidro e painel.
            fun ent(codigo: Int, chovendo: Boolean, agora: Long) = B.normalizedInput(codigo, chovendo, agora - 60_000L, 0.0, 0.0, true, agora)
            val h = SceneHold()
            assertEquals("sem dado de dia: fica sem cena (a foto que estava)", WeatherScene.UNKNOWN, h.offer(ent(-1, false, meioDia), 0L))
            assertEquals("chuva: sai do sem cena na hora", WeatherScene.OVERCAST_DAY, h.offer(ent(61, true, meioDia), 1_000L))
            assertEquals("céu limpo logo depois: segura a cena 15 min", WeatherScene.OVERCAST_DAY, h.offer(ent(0, false, meioDia), 60_000L))
            assertEquals("sem dado: fica a última", WeatherScene.OVERCAST_DAY, h.offer(ent(-1, false, meioDia), WeatherScene.SEGURA_MS + 2_000L))
            assertEquals("15 min depois troca", WeatherScene.CLEAR_DAY, h.offer(ent(0, false, meioDia), WeatherScene.SEGURA_MS + 2_000L))
            val n = SceneHold()
            assertEquals("sem dado à noite: Noite", WeatherScene.NIGHT, n.offer(ent(-1, false, meiaNoite), 0L))
            assertEquals("amanheceu sem dado: depois da espera, Vale (a Noite não fica o dia todo)", WeatherScene.CLEAR_DAY, n.offer(ent(-1, false, meioDia), WeatherScene.SEGURA_MS))
        } finally { java.util.TimeZone.setDefault(antes) }
    }

    /**
     * Revisão do #827, achado 1: uma entrada só. O clima velho (mais de 3 h) vira -1 e a chuva dele some, para todos os
     * chamadores; sem isso o descanso (código cru do modelo) e o painel (salvo de 3 h) puxavam a cena para lados opostos.
     */
    @Test fun cenaComEntradaNormalizada() {
        val B = br.paulo.tvlauncher.home.StripBackground
        val agora = 1_000_000_000_000L
        val fresca = B.normalizedInput(61, true, agora - 60_000L, 1.0, 2.0, false, agora)
        assertEquals(SceneInput(61, true, agora, 1.0, 2.0, false), fresca)
        val velha = B.normalizedInput(61, true, agora - B.CLIMA_VALE_MS - 1, 1.0, 2.0, false, agora)
        assertEquals("clima velho: sem código", -1, velha.codigo)
        assertFalse("clima velho: a chuva dele não conta", velha.chovendo)
        assertEquals("do futuro (relógio acertado): sem código", -1, B.normalizedInput(0, false, agora + B.CLIMA_VALE_MS + 1, 0.0, 0.0, true, agora).codigo)
        assertEquals("sem clima salvo", -1, B.normalizedInput(-1, true, agora, 0.0, 0.0, true, agora).codigo)
    }

    /**
     * Revisão do #827: o clima salvo pela HOME não anda com o descanso no ar. A entrada única fica com a leitura mais nova
     * que ainda vale entre a da HOME e a da previsão do descanso; velha (mais de 3 h) não conta, nem que seja a mais nova.
     */
    @Test fun leituraMaisNovaVale() {
        val B = br.paulo.tvlauncher.home.StripBackground
        val agora = 1_000_000_000_000L
        val homeVelha = Reading(61, true, agora - B.CLIMA_VALE_MS - 60_000L)
        val descanso = Reading(1, false, agora - 5 * 60_000L)
        assertEquals("o salvo passou das 3 h: vale a previsão do descanso", descanso, B.newestReading(listOf(homeVelha, descanso), agora))
        val homeNova = Reading(61, true, agora - 60_000L)
        assertEquals("a HOME salvou depois: vale a dela", homeNova, B.newestReading(listOf(homeNova, descanso), agora))
        assertEquals("a ordem da lista não importa", homeNova, B.newestReading(listOf(descanso, homeNova), agora))
        assertEquals("nenhuma vale: sem dado", -1, B.newestReading(listOf(homeVelha, Reading(-1, false, agora)), agora).codigo)
        assertEquals("do futuro (relógio acertado) não vale", descanso,
            B.newestReading(listOf(descanso, Reading(3, false, agora + B.CLIMA_VALE_MS + 1)), agora))
        // Relógio adiantado 2 h quando o descanso gravou e depois acertado pelo NTP: a leitura do futuro não ganha da
        // HOME medida agora (senão a Serra ficava sob céu limpo até o relógio alcançá-la).
        val doFuturo = Reading(61, true, agora + 3600_000L)
        val homeAgora = Reading(0, false, agora - 60_000L)
        assertEquals("do futuro perde para a já medida", homeAgora, B.newestReading(listOf(doFuturo, homeAgora), agora))
        assertEquals("do futuro perde em qualquer ordem", homeAgora, B.newestReading(listOf(homeAgora, doFuturo), agora))
        assertEquals("só a do futuro: ainda vale (sem outra)", doFuturo, B.newestReading(listOf(doFuturo, homeVelha), agora))
        val folga = Reading(2, false, agora + B.FUTURO_FOLGA_MS)
        assertEquals("dentro da folga conta como medida", folga, B.newestReading(listOf(homeAgora, folga), agora))
    }

    /**
     * Revisão do #827: a cena gravada no boot anterior não pode prender a foto. Gravada aos 60 s do boot de ontem, ela é
     * MENOR que o relógio de hoje aos 90 s; só a contagem de boots ([Held.boot]) mostra que é de outro boot.
     */
    @Test fun cenaDeOutroBootNaoSegura() {
        val B = br.paulo.tvlauncher.home.StripBackground
        val antes = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            val manha = java.time.Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
            val sol = B.normalizedInput(0, false, manha - 60_000L, 0.0, 0.0, true, manha)
            val ontem = Held(WeatherScene.NIGHT, 60_000L, 7)
            assertEquals("mesmo boot: a Noite segura os 15 min", Held(WeatherScene.NIGHT, 60_000L, 7), B.advance(ontem, sol, 90_000L, 7))
            assertEquals("outro boot: troca na hora para o Vale", Held(WeatherScene.CLEAR_DAY, 90_000L, 8), B.advance(ontem, sol, 90_000L, 8))
            val semBoot = Held(WeatherScene.NIGHT, 60_000L)
            assertEquals("gravada sem a contagem (versão anterior): conta como outro boot", WeatherScene.CLEAR_DAY, B.advance(semBoot, sol, 90_000L, 8).cena)
            assertEquals("sem a contagem dos dois lados: só o desde no futuro diz reinício", WeatherScene.NIGHT, B.advance(semBoot, sol, 90_000L).cena)
            // Pelo guarda: o boot vai junto com a cena.
            val arquivo = MemoryHoldStore()
            arquivo.write(ontem)
            assertEquals(WeatherScene.CLEAR_DAY, SceneHold(arquivo).offer(sol, 90_000L, 8))
            assertEquals(8, arquivo.read().boot)
            assertEquals(Held(WeatherScene.NIGHT, 9L, 3), B.heldFrom("NIGHT", 9L, 3))
        } finally { java.util.TimeZone.setDefault(antes) }
    }

    /**
     * Revisão do #827, achados 2 e 3: a cena guardada vale entre processos. Dois [SceneHold] com o mesmo guarda são a HOME
     * e o `:player` lendo o mesmo arquivo; com guardas separados (a cena na memória de cada processo, como antes) a foto
     * diverge, e este teste falha se o guarda deixar de ser compartilhado.
     */
    @Test fun cenaCompartilhadaEntreProcessos() {
        val B = br.paulo.tvlauncher.home.StripBackground
        val antes = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"))
        try {
            val meioDia = java.time.Instant.parse("2026-03-20T12:00:00Z").toEpochMilli()
            fun ent(codigo: Int, chovendo: Boolean) = B.normalizedInput(codigo, chovendo, meioDia - 60_000L, 0.0, 0.0, true, meioDia)
            val arquivo = MemoryHoldStore()
            val home = SceneHold(arquivo)
            assertEquals("a HOME vê chuva: Serra", WeatherScene.OVERCAST_DAY, home.offer(ent(61, true), 10_000L))
            // A chuva parou um minuto depois e Filmes (no :player) abre: climas diferentes nos dois momentos.
            val player = SceneHold(arquivo)
            assertEquals("o :player lê a cena guardada: segue a Serra da HOME", WeatherScene.OVERCAST_DAY, player.offer(ent(0, false), 70_000L))
            val sozinho = SceneHold(MemoryHoldStore())
            assertEquals("sem a cena compartilhada, o :player mostraria o Vale (a divergência do achado)", WeatherScene.CLEAR_DAY, sozinho.offer(ent(0, false), 70_000L))
            assertEquals("de volta à HOME: a mesma Serra", WeatherScene.OVERCAST_DAY, home.offer(ent(0, false), 80_000L))
            // Depois da espera, quem oferecer primeiro troca para todos.
            assertEquals("15 min depois o :player troca", WeatherScene.CLEAR_DAY, player.offer(ent(0, false), 10_000L + WeatherScene.SEGURA_MS))
            assertEquals("e a HOME segue a troca, mesmo com outra chuva logo depois", WeatherScene.CLEAR_DAY, home.offer(ent(61, true), 20_000L + WeatherScene.SEGURA_MS))
            assertEquals(Held(WeatherScene.CLEAR_DAY, 10_000L + WeatherScene.SEGURA_MS), arquivo.read())
            // TV reiniciada: o relógio monotônico recomeça; o "desde" gravado fica no futuro e a espera conta como cumprida.
            assertEquals("depois de reiniciar, a cena guardada não prende a foto", WeatherScene.OVERCAST_DAY, SceneHold(arquivo).offer(ent(61, true), 5_000L))
            assertEquals("e grava o desde do boot novo", 5_000L, arquivo.read().desdeMono)
            // Arquivo estragado ou de outra versão: sem cena (sai dela na hora).
            assertEquals(WeatherScene.UNKNOWN, B.heldFrom("CHUVA_DE_SAPO", 9L).cena)
            assertEquals(Held(WeatherScene.NIGHT, 9L), B.heldFrom("NIGHT", 9L))
            assertEquals(WeatherScene.UNKNOWN, B.heldFrom(null, 0L).cena)
        } finally { java.util.TimeZone.setDefault(antes) }
    }

    @Test fun iconeVivoDoMundo() {
        val M = br.paulo.tvlauncher.home.WorldMotion.Motion
        assertEquals(0f, M.drawOn(0f), 1e-4f)
        assertEquals("traço inteiro ao fim do desenho", 1f, M.drawOn(M.DRAW_MS), 1e-4f)
        assertEquals("o gesto não começa durante o desenho", 0f, M.calm(M.DRAW_MS / 2), 1e-4f)
        assertEquals(1f, M.calm(M.DRAW_MS + M.CALM_MS + 1f), 1e-4f)
        assertEquals("ciclo contínuo: volta ao mesmo ponto", M.breath(1234f), M.breath(1234f + M.CYCLE_MS), 1e-3f)
        assertEquals("respiração suave, nunca passa de 1", true, (0..12000 step 37).all { kotlin.math.abs(M.breath(it.toFloat())) <= 1f })
        assertEquals(0f, M.wave(0f), 1e-4f)
        // toca e descansa (29/11/2026): o 1º descanso vem depois do desenho, da entrada e de um ciclo inteiro
        assertEquals(M.DRAW_MS + M.CALM_MS + M.CYCLE_MS, M.PRIMEIRA_MS, 1e-3f)
        assertEquals("depois, um ciclo por vez", M.PRIMEIRA_MS + M.CYCLE_MS, M.proximaPausa(M.PRIMEIRA_MS), 1e-3f)
        assertEquals("descansa sempre na mesma pose", M.breath(M.PRIMEIRA_MS), M.breath(M.proximaPausa(M.proximaPausa(M.PRIMEIRA_MS))), 1e-3f)
        assertEquals("o descanso é bem maior que o gesto", true, M.DESCANSO_MS >= 5 * M.CYCLE_MS.toLong())
        assertEquals("o texto longo também descansa entre uma volta e outra", true,
            br.paulo.tvlauncher.home.StripLayer.ROLA_PAUSA >= M.DESCANSO_MS)
    }

    @Test fun animacoesDoMundo() {
        val K = br.paulo.tvlauncher.home.WorldScenes.Curvas
        assertEquals("padrão = Pequena cena (Paulo, 25/11/2026)", StripHome.WorldAnim.SCENE, StripHome.Options().worldAnim)
        assertEquals(0f, K.io(0f), 1e-4f); assertEquals(1f, K.io(1f), 1e-4f); assertEquals(0.5f, K.io(0.5f), 1e-4f)
        assertEquals("a mola chega no alvo", 1f, K.mola(1f), 0.01f)
        assertEquals("sem pulinho antes do fim da volta", 1f to 1f, K.pulinho(1f, 5.5f))
        assertEquals("loop sem fim: a mesma volta se repete", K.pulinho(5.0f, 5.5f).second, K.pulinho(5.0f + 5.5f * 3, 5.5f).second, 1e-3f)
        assertEquals("acendem em sequência", listOf(false, false, false), (0..2).map { K.acende(0.1f, 5.5f, it, 3) })
        assertEquals(listOf(true, true, true), (0..2).map { K.acende(5.5f * 0.77f, 5.5f, it, 3) })
    }

    @Test fun descricaoDoCardEmFoco() {
        fun i(id: String, nome: String = id, sub: String = "", s: CruzLogica.Situacao? = null) = StripHome.Itens(id, nome, sub, s)
        assertEquals("nome do card + estado, sem o rótulo", "**TV** Jornal Hoje · faltam 25 min", StripHome.doCard(i("tv", "TV", "Canais", CruzLogica.Situacao("No ar", "Jornal Hoje · faltam 25 min", "tv"))))
        assertEquals("**Netflix** Filmes e séries", StripHome.doCard(i("app:n", "Netflix", "Filmes e séries")))
        assertEquals("linhas viram ·", "**Clima** 34° · Previsão", StripHome.doCard(i("t:clima", "Clima", "34°\nPrevisão")))
        assertEquals("sem linha de baixo: só o nome", "**Rádio**", StripHome.doCard(i("radio", "Rádio")))
        assertEquals("não repete o nome", "**Casa**", StripHome.doCard(i("casa", "Casa", "casa")))
    }

    /** Grade de 2 linhas: 5 itens = colunas [0,1] [2,3] [4]. */
    @Test fun gradeDeTresLinhasDasFileiras() {
        // 7 cards: colunas [0,1,2] [3,4,5] [6]
        fun g(t: Tecla, sel: Int) = StripHome.passo(t, 1, sel, 7, linhas = 3)
        assertEquals("▼ desce na coluna", 2, g(Tecla.BAIXO, 1).paraSel)
        assertEquals("▼ na última linha vai ao mundo de baixo", StripHome.Passo(Tecla.DIREITA), g(Tecla.BAIXO, 5))
        assertEquals("▲ sobe na coluna", 3, g(Tecla.CIMA, 4).paraSel)
        assertEquals("▲ na 1ª linha vai ao mundo de cima", StripHome.Passo(Tecla.ESQUERDA), g(Tecla.CIMA, 3))
        assertEquals("▶ mesma linha da coluna seguinte", 4, g(Tecla.DIREITA, 1).paraSel)
        assertEquals("▶ coluna curta: o último card", 6, g(Tecla.DIREITA, 5).paraSel)
        assertNull("▶ na última coluna para", g(Tecla.DIREITA, 6).paraSel)
        assertNull("◀ na 1ª coluna para", g(Tecla.ESQUERDA, 2).paraSel)
        assertEquals("▼ no último card (coluna curta) vai ao mundo de baixo", StripHome.Passo(Tecla.DIREITA), g(Tecla.BAIXO, 6))
    }

    @Test fun gradeDeDuasLinhas() {
        fun g(t: Tecla, sel: Int, cat: Int = 1) = StripHome.passo(t, cat, sel, 5, grade = true)
        assertEquals("▶ pula a coluna", 2, g(Tecla.DIREITA, 0).paraSel)
        assertEquals("▶ da linha de baixo vai à última coluna (só a de cima)", 4, g(Tecla.DIREITA, 3).paraSel)
        assertNull("▶ na última coluna para", g(Tecla.DIREITA, 4).paraSel)
        assertNull("... sem trocar de mundo", g(Tecla.DIREITA, 4).tecla)
        assertEquals("◀ volta a coluna", 1, g(Tecla.ESQUERDA, 3).paraSel)
        assertNull("◀ na 1ª coluna para", g(Tecla.ESQUERDA, 1).paraSel)
        assertEquals("▼ na linha de cima desce", 3, g(Tecla.BAIXO, 2).paraSel)
        assertEquals("▼ na linha de baixo troca o mundo", StripHome.Passo(Tecla.DIREITA), g(Tecla.BAIXO, 3))
        assertEquals("▼ sem ninguém embaixo troca o mundo", StripHome.Passo(Tecla.DIREITA), g(Tecla.BAIXO, 4))
        assertEquals("▲ na linha de baixo sobe", 0, g(Tecla.CIMA, 1).paraSel)
        assertEquals("▲ na linha de cima troca o mundo", StripHome.Passo(Tecla.ESQUERDA), g(Tecla.CIMA, 2))
        assertTrue("▲ na linha de cima do 1º mundo sobe para a Ilha", g(Tecla.CIMA, 0, cat = 0).subirTopo)
        assertEquals(3, StripHome.colunas(5, true)); assertEquals(5, StripHome.colunas(5, false))
        assertEquals(1, StripHome.linhaDaGrade(3, true)); assertEquals(1, StripHome.coluna(3, true))
    }

    @Test fun jeitoDosCardsPorMundo() {
        val geral = StripHome.DEFAULT
        assertEquals("sem o dele, segue o geral", geral, StripHome.doMundo(geral, null))
        assertEquals(StripHome.Format.ROUND, StripHome.doMundo(geral, StripHome.Format.ROUND.ordinal).format)
        assertEquals("número estranho = o geral", geral, StripHome.doMundo(geral, 99))
        assertEquals("ordem guardada não muda", listOf(0, 1, 2), listOf(StripHome.Format.WIDE, StripHome.Format.CLASSIC, StripHome.Format.SQUARE).map { it.ordinal })
        val r = geral.copy(format = StripHome.Format.ROUND)
        assertEquals("redondo é círculo", r.cardH / 2f, r.raio)
        assertEquals(r.cardH + StripHome.NOME_EMBAIXO, r.blocoH)
        val gr = geral.copy(format = StripHome.Format.GRID)
        assertEquals(2 * gr.cardH + StripHome.VAO_GRADE, gr.blocoH)
        assertTrue(StripHome.Format.ONLY.banner && StripHome.Format.GRID.banner && StripHome.Format.LOGO.banner && !StripHome.Format.ROUND.banner)
        assertFalse(StripHome.Format.GRID.nomeNoFoco || StripHome.Format.ROUND.nomeNoFoco)
        val o = br.paulo.tvlauncher.home.WorldOptions.Options(cards = 5)
        assertEquals(o, br.paulo.tvlauncher.home.WorldOptions.Rules.read(br.paulo.tvlauncher.home.WorldOptions.Rules.write(o)))
        assertNull(br.paulo.tvlauncher.home.WorldOptions.Rules.read("{\"sort\":\"az\"}").cards)
    }

    /**
     * Sala v478734 (29/11/2026): com o foco na barra de cima, a home descia 34 dp e a barra única ficava cortada no pé da
     * tela. Na barra embaixo e na barra única os cards moram no pé: a descida só vale para a cruz.
     */
    @Test fun barraUnicaNaoDesceComABarraDeCima() {
        val fonte = CodeSource.file("MainActivity.kt").readText()
        val desce = fonte.lines().filter { "translationY(if (recolher) 0f else dp(34)" in it }
        assertEquals(1, desce.size)
        assertTrue(desce[0], "cruz?.barra != true" in desce[0] && "cruz?.faixa != true" in desce[0])
    }
}
