package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.BuscaAjustes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BuscaAjustesTest {
    private val g = BuscaAjustes.grupos("letra,fonte,texto,tamanho;wifi,rede,internet;protetor,descanso,screensaver")
    private val e = listOf(
        BuscaAjustes.Entrada(2, "Tamanho do texto", "Vale para todas as telas do launcher"),
        BuscaAjustes.Entrada(5, "Rede da casa", "Wi-Fi e cabo"),
        BuscaAjustes.Entrada(2, "Tela de descanso", "O que aparece quando a TV fica parada"),
        BuscaAjustes.Entrada(7, "Senha do painel", "PIN pedido no celular"),
    )

    @Test fun por_nome() { assertEquals("Tamanho do texto", BuscaAjustes.procurar(e, "tamanho", g).first().titulo) }

    @Test fun por_sinonimo() {
        assertEquals("Tamanho do texto", BuscaAjustes.procurar(e, "fonte", g).single().titulo)
        assertEquals("Tamanho do texto", BuscaAjustes.procurar(e, "letra", g).single().titulo)
        assertEquals("Tela de descanso", BuscaAjustes.procurar(e, "protetor", g).single().titulo)
        assertEquals("Rede da casa", BuscaAjustes.procurar(e, "internet", g).single().titulo)
    }

    @Test fun titulo_antes_da_explicacao() {
        val r = BuscaAjustes.procurar(e + BuscaAjustes.Entrada(1, "Senha", "a do texto"), "texto", g)
        assertEquals("Tamanho do texto", r.first().titulo)
    }

    @Test fun todas_as_palavras_e_uma_letra_errada() {
        assertTrue(BuscaAjustes.procurar(e, "senha wifi", g).isEmpty())
        assertEquals("Senha do painel", BuscaAjustes.procurar(e, "painle", g).single().titulo)
    }

    /**
     * Caça de 03/12/2026 (TV da Sala): "simples", "falar", "placar" e "Netflix" não achavam nada, e "ler" achava
     * "Alertas" (pedaço do meio da palavra). Linhas como na tela de verdade, com as palavras extras de cada uma.
     */
    private val sala = listOf(
        BuscaAjustes.Entrada(0, "Alertas oficiais de tempo", "Um cartão por cima de qualquer app quando o serviço meteorológico avisa"),
        BuscaAjustes.Entrada(0, "Tela fácil", "Cartões grandes e nome falado", palavras = "simples,facil;falar,fala,voz"),
        BuscaAjustes.Entrada(0, "Ler em voz alta o que está em foco, em todas as telas do launcher", "", palavras = "falar,fala,narrador,leitor de tela"),
        BuscaAjustes.Entrada(0, "Próximo jogo do seu time no item TV da tela inicial", "", palavras = "placar,futebol,esporte,partida"),
        BuscaAjustes.Entrada(4, "Botões do controle", "Toque, segurar, duplo e triplo em cada botão", palavras = "botao de app,atalho;netflix,youtube,prime video"),
        BuscaAjustes.Entrada(8, "Netflix no boot", "linha de teste com a marca no título"),
        BuscaAjustes.Entrada(2, "Senha", "o texto fala da senha"),
    )

    private fun titulos(termo: String) = BuscaAjustes.procurar(sala, termo, g).map { it.titulo }

    @Test fun simples_acha_a_tela_facil() { assertEquals(listOf("Tela fácil"), titulos("simples")) }

    @Test fun falar_acha_as_linhas_de_voz() {
        val r = titulos("falar")
        assertTrue("\"falar\" devia achar a leitura em voz alta: $r", "Ler em voz alta o que está em foco, em todas as telas do launcher" in r)
        assertTrue("\"falar\" devia achar a Tela fácil (nome falado): $r", "Tela fácil" in r)
    }

    @Test fun placar_acha_o_jogo_do_time() { assertEquals(listOf("Próximo jogo do seu time no item TV da tela inicial"), titulos("placar")) }

    @Test fun netflix_acha_os_botoes() {
        assertTrue(titulos("Netflix").toString(), "Botões do controle" in titulos("Netflix"))
        assertTrue(titulos("NÉTFLIX").toString(), "Botões do controle" in titulos("NÉTFLIX"))
    }

    /**
     * Título antes de palavra extra MESMO com o título mais comprido (revisão de 03/12/2026: no teste antigo o título que
     * batia era o mais curto, e o desempate por tamanho já o punha na frente; o teste passava sem provar a ordem).
     */
    @Test fun titulo_vem_antes_da_palavra_extra_mesmo_mais_comprido() {
        val longo = BuscaAjustes.Entrada(8, "Abrir a Netflix ou outro app de streaming ao ligar a TV", "")
        val curto = BuscaAjustes.Entrada(4, "Botões", "", palavras = "netflix,youtube")
        assertTrue(longo.titulo.length > curto.titulo.length)
        assertEquals(listOf(longo.titulo, curto.titulo), BuscaAjustes.procurar(listOf(curto, longo), "netflix", g).map { it.titulo })
        assertEquals(listOf(longo.titulo, curto.titulo), BuscaAjustes.procurar(listOf(longo, curto), "netflix", g).map { it.titulo })
    }

    /** Mesmo tamanho: o desempate não decide, só a ordem por onde bateu (título, explicação, palavra extra). */
    @Test fun titulo_explicacao_e_palavra_extra_com_titulos_do_mesmo_tamanho() {
        val peloTitulo = BuscaAjustes.Entrada(1, "Placar ao vivo!", "")
        val pelaExplicacao = BuscaAjustes.Entrada(2, "Jogo do seu tim", "o placar do jogo")
        val pelaPalavra = BuscaAjustes.Entrada(3, "Cartão do time!", "", palavras = "placar,futebol")
        assertEquals(setOf(15), setOf(peloTitulo.titulo.length, pelaExplicacao.titulo.length, pelaPalavra.titulo.length))
        val esperado = listOf(peloTitulo.titulo, pelaExplicacao.titulo, pelaPalavra.titulo)
        for (ordem in listOf(listOf(pelaPalavra, pelaExplicacao, peloTitulo), listOf(peloTitulo, pelaPalavra, pelaExplicacao)))
            assertEquals(esperado, BuscaAjustes.procurar(ordem, "placar", g).map { it.titulo })
    }

    @Test fun ler_nao_acha_pedaco_do_meio_da_palavra() {
        val r = titulos("ler")
        assertTrue("\"ler\" achou \"Alertas\" pelo meio da palavra: $r", "Alertas oficiais de tempo" !in r)
        assertEquals("Ler em voz alta o que está em foco, em todas as telas do launcher", r.first())
        assertTrue("\"ertas\" não começa palavra nenhuma", titulos("ertas").isEmpty())
        assertEquals(listOf("Alertas oficiais de tempo"), titulos("alert"))   // começo de palavra ainda vale
    }

    @Test fun palavra_extra_vem_depois_do_titulo_e_da_explicacao() {
        // "fala": no título de ninguém; na explicação de uma linha de título MAIS COMPRIDO que os das linhas que só têm
        // "fala" nas palavras extras (Tela fácil), para o desempate por tamanho não esconder a ordem.
        val explicacao = BuscaAjustes.Entrada(2, "Senha do painel no celular e na TV", "o texto fala da senha")
        val l = listOf(
            BuscaAjustes.Entrada(0, "Tela fácil", "Cartões grandes", palavras = "simples;falar,fala,voz"),
            BuscaAjustes.Entrada(0, "Ler em foco", "", palavras = "falar,fala,narrador"),
            explicacao,
        )
        val r = BuscaAjustes.procurar(l, "fala", g).map { it.titulo }
        assertTrue(l.all { it === explicacao || it.titulo.length < explicacao.titulo.length })
        assertEquals(explicacao.titulo, r.first())
        assertEquals(3, r.size)
    }

    /**
     * Revisão de 03/12/2026: a normalização só guardava a-z e 0-9, e em ar/el/hi/ja/ko/ru/th/uk/zh a busca não achava
     * NADA (o termo virava vazio). Letras e números de toda escrita valem; ja/zh/th não separam palavras com espaço, então
     * um pedaço do meio vale nelas.
     */
    @Test fun outras_escritas() {
        val l = listOf(
            BuscaAjustes.Entrada(0, "Кнопки пульта", "Нажатие, удержание"),          // ru
            BuscaAjustes.Entrada(1, "Розмір тексту", "Для всіх екранів"),             // uk
            BuscaAjustes.Entrada(2, "リモコンのボタン", "押す、長押し"),                     // ja
            BuscaAjustes.Entrada(3, "遥控器按钮", "按下、长按"),                           // zh
            BuscaAjustes.Entrada(4, "أزرار جهاز التحكم", "ضغط، ضغط مطوّل"),              // ar
            BuscaAjustes.Entrada(5, "ปุ่มรีโมต", "กด กดค้าง"),                               // th
            BuscaAjustes.Entrada(6, "रिमोट बटन", "दबाना, देर तक दबाना"),                   // hi
            BuscaAjustes.Entrada(7, "리모컨 버튼", "누르기, 길게 누르기"),                     // ko
            BuscaAjustes.Entrada(8, "Κουμπιά τηλεχειριστηρίου", "Πάτημα"),              // el
        )
        fun t(termo: String) = BuscaAjustes.procurar(l, termo, emptyList()).map { it.aba }
        assertEquals(listOf(0), t("пульт"))
        assertEquals(listOf(0), t("КНОПКИ"))
        assertTrue("ru: pedaço do meio de palavra separada por espaço não vale", t("уль").isEmpty())
        assertEquals(listOf(1), t("тексту"))
        assertEquals(listOf(2), t("ボタン"))            // sem espaço: meio da frase
        assertEquals(listOf(2), t("リモコン"))
        assertEquals(listOf(3), t("按钮"))
        assertEquals(listOf(3), t("遥控"))
        assertEquals(listOf(4), t("أزرار"))
        assertEquals(listOf(4), t("التحكم"))
        assertEquals(listOf(4), t("التَّحَكُّم"))         // com os sinais de vogal (harakat), como no teclado
        assertEquals(listOf(5), t("รีโมต"))
        assertEquals(listOf(6), t("बटन"))
        assertEquals(listOf(6), t("रिमोट"))
        assertEquals(listOf(7), t("버튼"))
        assertEquals(listOf(8), t("κουμπιά"))
        assertEquals(listOf(8), t("ΚΟΥΜΠΙΑ"))          // maiúscula grega sem acento acha a palavra com acento
        assertEquals(listOf(2), t("長押し"))             // explicação também
    }

    @Test fun sinonimos_em_outras_escritas() {
        val ru = BuscaAjustes.grupos("шрифт,буквы,текст;wifi,сеть,интернет")
        val l = listOf(BuscaAjustes.Entrada(0, "Размер текста", ""), BuscaAjustes.Entrada(1, "Домашняя сеть", ""))
        assertEquals(listOf("Размер текста"), BuscaAjustes.procurar(l, "шрифт", ru).map { it.titulo })
        assertEquals(listOf("Домашняя сеть"), BuscaAjustes.procurar(l, "интернет", ru).map { it.titulo })
        val ja = BuscaAjustes.grupos("フォント,文字,テキスト")
        assertEquals(listOf("文字サイズ"), BuscaAjustes.procurar(listOf(BuscaAjustes.Entrada(0, "文字サイズ", "")), "フォント", ja).map { it.titulo })
    }

    @Test fun normalizacao_latina_igual_a_de_antes() {
        assertEquals("tela facil", BuscaAjustes.normalizar("Tela  FÁCIL!"))
        assertEquals("wi fi 5ghz", BuscaAjustes.normalizar("Wi-Fi (5GHz)"))
        assertEquals("istanbul", BuscaAjustes.normalizar("İstanbul"))
        assertEquals("", BuscaAjustes.normalizar(" · — ★ "))
    }

    @Test fun mexidos_ha_pouco() {
        var l = emptyList<BuscaAjustes.Recente>()
        for (i in 1..10) l = BuscaAjustes.lembrar(l, 0, "linha $i", i.toLong())
        assertEquals(BuscaAjustes.MAX_RECENTES, l.size)
        assertEquals("linha 10", l.first().titulo)
        l = BuscaAjustes.lembrar(l, 0, "linha 5", 99)
        assertEquals("linha 5", l.first().titulo); assertEquals(BuscaAjustes.MAX_RECENTES, l.size)
        assertEquals(l, BuscaAjustes.ler(BuscaAjustes.texto(l)))
        assertTrue(BuscaAjustes.ler("lixo").isEmpty())
    }
}
