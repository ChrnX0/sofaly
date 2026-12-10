package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.M3u
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Atributos do #EXTINF com aspas simples ou sem aspas (10/12/2026). Antes só valia chave="valor": numa lista com
 * tvg-id='x' o canal perdia o guia, o logotipo, o grupo e o número. Dados inventados.
 */
class M3uAspasTest {
    @Test
    fun aspasSimplesEValorSemAspasSaoLidos() {
        val l = M3u.lerExtinf("#EXTINF:-1 tvg-id='c1' tvg-chno=7 group-title='Notícias, Mundo' tvg-logo=\"http://x.invalid/a.png\",Canal Um")
        assertEquals("c1", l.first["tvg-id"])
        assertEquals("7", l.first["tvg-chno"])
        assertEquals("Notícias, Mundo", l.first["group-title"])
        assertEquals("http://x.invalid/a.png", l.first["tvg-logo"])
        assertEquals("Canal Um", l.second)
    }

    @Test
    fun aspasDuplasContinuamComoAntes() {
        val l = M3u.lerExtinf("#EXTINF:-1 tvg-name=\"L'Équipe, ao vivo\" group-title=\"X\",Nome")
        assertEquals("L'Équipe, ao vivo", l.first["tvg-name"])
        assertEquals("X", l.first["group-title"])
        assertEquals("Nome", l.second)
    }

    @Test
    fun apostrofoNoNomeDepoisDaVirgulaNaoAbreAspas() {
        val l = M3u.lerExtinf("#EXTINF:-1 group-title=Esportes,Rock 'n' Roll TV")
        assertEquals("Esportes", l.first["group-title"])
        assertEquals("Rock 'n' Roll TV", l.second)
    }

    @Test
    fun listaInteiraComAspasSimplesDaCanalComGuiaENumero() {
        val canais = M3u.ler("#EXTM3U\n#EXTINF:-1 tvg-id='c1' tvg-chno='7' group-title='Notícias',Canal Um\nhttp://s.invalid/1.m3u8\n")
        assertEquals(1, canais.size)
        assertEquals("c1", canais[0].guiaId)
        assertEquals(7, canais[0].numero)
        assertEquals("Notícias", canais[0].grupo)
    }
}
