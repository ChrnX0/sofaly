package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.M3u
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Testes de propriedade do M3U (caça de EPG/M3U): sorteia listas com nomes e grupos difíceis (vírgula, "=", acento) e
 * confere o que TEM que valer: ordem e URL preservadas, nome/grupo voltam inteiros, número e id únicos, tvg-chno respeitado.
 */
class M3uPropriedadesTest {
    private val SEMENTE = 20261211L
    private val pedacos = listOf("Globo", "A, B", "x=y", "Notícias", "日本", "HD", "Rádio 1", "tvg-id", "A&B", "50% off", "café", "é")
    private fun texto(rnd: Random): String {
        val t = (0..rnd.nextInt(0, 3)).joinToString(" ") { pedacos[rnd.nextInt(pedacos.size)] }.trim()
        return t.ifEmpty { "N" }
    }

    private class E(val nome: String, val grupo: String, val id: String, val chno: Int?, val url: String)

    @Test
    fun listaAleatoriaPreservaOrdemUrlNomeGrupoEUnicidade() {
        repeat(200) { rodada ->
            val rnd = Random(SEMENTE * 31 + rodada)
            val es = (1..rnd.nextInt(1, 40)).map { i ->
                E(texto(rnd), texto(rnd), if (rnd.nextInt(3) == 0) "" else "id${rnd.nextInt(8)}",
                    if (rnd.nextInt(3) == 0) rnd.nextInt(1, 30) else null, "http://s.example/c$i.m3u8?t=${rnd.nextInt(100)}")
            }
            val m3u = buildString {
                append("#EXTM3U\r\n")
                es.forEach {
                    append("#EXTINF:-1")
                    if (it.id.isNotEmpty()) append(" tvg-id=\"${it.id}\"")
                    if (it.chno != null) append(" tvg-chno=\"${it.chno}\"")
                    append(" group-title=\"${it.grupo}\",${it.nome}\r\n${it.url}\r\n")
                }
            }
            val l = M3u.ler(m3u)
            val msg = "rodada=$rodada"
            assertEquals(msg, es.size, l.size)
            l.forEachIndexed { i, c ->
                assertEquals("$msg i=$i url", es[i].url, c.url)
                assertEquals("$msg i=$i nome", es[i].nome, c.nome)
                assertEquals("$msg i=$i grupo", es[i].grupo, c.grupo)
            }
            assertEquals("$msg ids únicos", l.size, l.map { it.id }.toSet().size)
            assertEquals("$msg números únicos", l.size, l.map { it.numero }.toSet().size)
            assertTrue(msg, l.all { it.numero >= 1 })
            // quem pediu tvg-chno ainda livre ganha esse número: o 1º de cada número pedido o recebe
            val vistos = HashSet<Int>()
            es.forEachIndexed { i, e -> val n = e.chno; if (n != null && vistos.add(n) && l.take(i).none { it.numero == n })
                assertEquals("$msg i=$i chno", n, l[i].numero) }
        }
    }

    @Test
    fun guiaDaListaAchaOPrimeiroLinkHttp() {
        val rnd = Random(SEMENTE)
        repeat(200) {
            val bons = (1..rnd.nextInt(1, 4)).map { "https://g.example/$it.xml" }
            val lixo = listOf("", "file:///x", "ftp://a/b", "javascript:1")
            val lista = (lixo.shuffled(rnd).take(rnd.nextInt(0, 3)) + bons).joinToString(",")
            val esperado = bons[0].takeIf { _ -> lista.split(',').first { it.startsWith("http") } == bons[0] }
            val r = M3u.guiaDaLista("#EXTM3U x-tvg-url=\"$lista\"\n#EXTINF:-1,A\nhttp://a.example/x")
            assertEquals(lista, lista.split(',').first { it.startsWith("http") }, r)
            if (esperado != null) assertEquals(bons[0], r)
        }
    }
}
