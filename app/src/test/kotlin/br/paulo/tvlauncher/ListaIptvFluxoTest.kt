package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.PlayerFiltro
import br.paulo.tvlauncher.player.PlayerLista
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fluxo normal de uma lista IPTV pessoal, do texto até o que aparece na tela (checklist 3, 37, 135): importar o M3U,
 * favoritar, a lista ser reimportada em outra ordem, esconder categoria, adulto fechado até o PIN. Cada peça já tem
 * teste próprio; aqui o teste cola as peças. Dados inventados. Não prova a TV nem o player.
 */
class ListaIptvFluxoTest {
    private fun m3u(vararg entradas: String, cab: String = """#EXTM3U x-tvg-url="http://guia.invalid/g.xml.gz"""") =
        "﻿" + (listOf(cab) + entradas.flatMap { it.split("\n") }).joinToString("\r\n")

    private val noticias = "#EXTINF:-1 tvg-id=\"n1\" group-title=\"Notícias\",Jornal Um\nhttp://s.invalid/n1.m3u8"
    private val hd = "#EXTINF:-1 group-title=\"Esportes\",Arena HD\nhttp://s.invalid/a-hd.m3u8"
    private val arena2 = "#EXTINF:-1 group-title=\"Esportes\",Arena HD\nhttp://s.invalid/a-reserva.m3u8"   // mesmo nome: reserva
    private val adulto = "#EXTINF:-1 group-title=\"Adulto\",Noite\nhttp://s.invalid/x.m3u8"
    private val solto = "#EXTINF:-1,Sem grupo\nhttp://s.invalid/s.m3u8"

    @Test fun importaComBomECrlfELeOGuiaDaPropriaLista() {
        val texto = m3u(noticias, hd, arena2, adulto, solto)
        assertEquals("http://guia.invalid/g.xml.gz", M3u.guiaDaLista(texto))
        val canais = M3u.ler(texto)
        assertEquals(5, canais.size)
        assertEquals(canais.size, canais.map { it.id }.toSet().size)   // dois "Arena HD" não dividem a mesma chave
        assertEquals("Jornal Um", canais[0].nome)
        assertEquals((1..5).toList(), canais.map { it.numero })
    }

    @Test fun favoritoSegueOCanalQuandoAListaMudaDeOrdem() {
        val a = M3u.ler(m3u(noticias, hd, arena2, adulto, solto))
        val reserva = a.first { it.url.endsWith("a-reserva.m3u8") }
        val favoritos = PlayerLista.alternarFavorito(emptySet(), reserva.id)
        val b = M3u.ler(m3u(solto, arena2, adulto, hd, noticias))   // servidor reordenou tudo
        val naNovaLista = PlayerLista.filtrar(b, PlayerLista.FAVORITOS, favoritos, emptyList())
        assertEquals(1, naNovaLista.size)
        assertTrue("o favorito tem de continuar a reserva, não o outro Arena HD", naNovaLista[0].url.endsWith("a-reserva.m3u8"))
        assertEquals(1, PlayerLista.grupos(b, favoritos, emptyList())[1].quantos)
    }

    @Test fun categoriaEscondidaSomeDaListaEDoZapping() {
        val canais = M3u.ler(m3u(noticias, hd, arena2, solto))
        val filtro = PlayerFiltro.Filtro(ocultas = setOf("Esportes"))
        val visiveis = PlayerFiltro.aplicar(canais, filtro)
        assertEquals(listOf("Jornal Um", "Sem grupo"), visiveis.map { it.nome })
        val zapping = PlayerLista.listaDeZapping(visiveis, PlayerLista.TODOS, emptySet(), emptyList(), visiveis[0])
        assertFalse(zapping.any { it.grupo == "Esportes" })
        assertTrue(PlayerLista.grupos(visiveis, emptySet(), emptyList()).none { it.chave == "g:Esportes" })
        // depois do PIN (mostrarOcultas) tudo volta
        assertEquals(4, PlayerFiltro.aplicar(canais, filtro.copy(mostrarOcultas = true)).size)
    }

    @Test fun adultoFicaFechadoAteLiberar() {
        val canais = M3u.ler(m3u(noticias, adulto, solto))
        val fechado = PlayerFiltro.Filtro(ocultas = PlayerFiltro.ocultasEfetivas(canais, emptySet(), emptySet()))
        assertEquals(listOf("Jornal Um", "Sem grupo"), PlayerFiltro.aplicar(canais, fechado).map { it.nome })
        val liberado = PlayerFiltro.Filtro(ocultas = PlayerFiltro.ocultasEfetivas(canais, emptySet(), setOf("Adulto")))
        assertEquals(3, PlayerFiltro.aplicar(canais, liberado).size)
    }

    @Test fun urlQueNaoEhHttpNaoEntraNaLista() {
        val canais = M3u.ler(m3u("#EXTINF:-1,Ruim\nfile:///sdcard/x.mp4", noticias))
        assertEquals(1, canais.size)
        assertNotNull(canais.firstOrNull { it.nome == "Jornal Um" })
    }
}
