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
        BuscaAjustes.Entrada(0, "Tela fácil", "Cartões grandes e nome falado", palavras = "simples,modo simples,facil;falar,fala,voz"),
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

    @Test fun netflix_acha_os_botoes_e_titulo_vem_antes() {
        assertEquals(listOf("Netflix no boot", "Botões do controle"), titulos("Netflix"))
        assertEquals(listOf("Netflix no boot", "Botões do controle"), titulos("NÉTFLIX"))
    }

    @Test fun ler_nao_acha_pedaco_do_meio_da_palavra() {
        val r = titulos("ler")
        assertTrue("\"ler\" achou \"Alertas\" pelo meio da palavra: $r", "Alertas oficiais de tempo" !in r)
        assertEquals("Ler em voz alta o que está em foco, em todas as telas do launcher", r.first())
        assertTrue("\"ertas\" não começa palavra nenhuma", titulos("ertas").isEmpty())
        assertEquals(listOf("Alertas oficiais de tempo"), titulos("alert"))   // começo de palavra ainda vale
    }

    @Test fun palavra_extra_vem_depois_do_titulo_e_da_explicacao() {
        // "fala": no título de ninguém; na explicação da "Senha"; palavra extra da Tela fácil e da leitura em voz alta.
        val r = titulos("fala")
        assertEquals("Senha", r.first())
        assertEquals(3, r.size)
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
