package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.IdCanal
import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.Xtream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.Reader

/**
 * Caça de 04/12/2026 (dados extremos): listas IPTV no limite do que a TV aceita. Cada caso é uma lista que um servidor
 * quebrado ou mal configurado manda de verdade: números de canal "ocupando" a frente da lista, nomes enormes e o JSON de um
 * painel Xtream colado como se fosse M3U (uma linha só de dezenas de MB).
 */
class ListasGigantesTest {
    private val conta = Xtream.Conta("http://e.invalid", "u", "s")

    private fun ms(bloco: () -> Unit): Long { val t = System.nanoTime(); bloco(); return (System.nanoTime() - t) / 1_000_000 }

    /** O menor de 3 tempos (o 1º aquece o JIT). */
    private fun melhor(bloco: () -> Unit): Long = (1..3).minOf { ms(bloco) }

    /**
     * Tempo relativo, não absoluto (a máquina da CI varia): a lista com números na frente pode custar no máximo o triplo
     * de uma lista comum do mesmo tamanho. Antes custava ~10x (100 milhões de consultas ao conjunto de números: meio
     * segundo no computador, segundos na TV de 32 bits).
     */
    private fun semQuadratico(nome: String, comum: Long, frente: Long) =
        assertTrue("$nome: lista com números na frente levou $frente ms, a comum $comum ms", frente <= comum * 3 + 30)

    /** M3U com metade dos canais pedindo os números 10001..20000 e a outra metade sem número. */
    private fun m3uNumerosNaFrente(): String = buildString {
        val metade = M3u.MAX_CANAIS / 2
        for (i in 1..metade) append("#EXTINF:-1 tvg-chno=\"${metade + i}\",Com $i\nhttp://e.invalid/c$i.ts\n")
        for (i in 1..metade) append("#EXTINF:-1,Sem $i\nhttp://e.invalid/s$i.ts\n")
    }

    @Test fun numerosNaFrenteNaoDeixamACargaQuadratica() {
        val texto = m3uNumerosNaFrente()
        val comum = (1..M3u.MAX_CANAIS).joinToString("") { "#EXTINF:-1,Canal $it\nhttp://e.invalid/c$it.ts\n" }
        val tComum = melhor { M3u.ler(comum) }
        var canais = emptyList<br.paulo.tvlauncher.player.Canal>()
        val t = melhor { canais = M3u.ler(texto) }
        assertEquals(M3u.MAX_CANAIS, canais.size)
        assertEquals("números repetidos", canais.size, canais.map { it.numero }.toSet().size)
        // Os mesmos números de antes: o 1º sem número fica com o primeiro livre depois do 20000.
        assertEquals(M3u.MAX_CANAIS / 2 + 1, canais[0].numero)
        assertEquals(M3u.MAX_CANAIS + 1, canais[M3u.MAX_CANAIS / 2].numero)
        assertEquals(M3u.MAX_CANAIS + M3u.MAX_CANAIS / 2, canais.last().numero)
        semQuadratico("M3U", tComum, t)
    }

    @Test fun xtreamComNumerosNaFrenteTambem() {
        val metade = M3u.MAX_CANAIS / 2
        val objetos = (1..metade).map { JSONObject().put("stream_id", it).put("num", metade + it).put("name", "Com $it") } +
            (1..metade).map { JSONObject().put("stream_id", metade + it).put("name", "Sem $it") }
        val comuns = (1..M3u.MAX_CANAIS).map { JSONObject().put("stream_id", it).put("name", "Canal $it") }
        val tComum = melhor { Xtream.lerCanais(comuns.asSequence(), conta) }
        var canais = emptyList<br.paulo.tvlauncher.player.Canal>()
        val t = melhor { canais = Xtream.lerCanais(objetos.asSequence(), conta) }
        assertEquals(M3u.MAX_CANAIS, canais.size)
        assertEquals(canais.size, canais.map { it.numero }.toSet().size)
        assertEquals(M3u.MAX_CANAIS + 1, canais[metade].numero)
        semQuadratico("Xtream", tComum, t)
    }

    @Test fun mesmaNumeracaoDeAntesNumaListaComum() {
        // Números pedidos repetidos, fora da faixa e buracos: o resultado tem de ser o do jeito antigo (laço a partir da posição).
        val pedidos = listOf("3", "3", "", "1", "99999", "100000", "", "2", "", "", "5", "-1", "")
        val texto = pedidos.mapIndexed { i, p ->
            val chno = if (p.isEmpty()) "" else " tvg-chno=\"$p\""
            "#EXTINF:-1$chno,C$i\nhttp://e.invalid/$i.ts"
        }.joinToString("\n")
        val antigo = ArrayList<Int>().also { usados ->
            pedidos.forEachIndexed { i, p ->
                val pedido = p.toIntOrNull()?.takeIf { it in 1..99_999 && it !in usados }
                var n = pedido ?: (i + 1)
                if (pedido == null) while (n in usados) n++
                usados += n
            }
        }
        assertEquals(antigo, M3u.ler(texto).map { it.numero })
    }

    @Test fun nomeEnormeFicaCurtoSemMudarOId() {
        val nome = "Canal " + "muito ".repeat(200_000)   // 1,2 milhão de letras
        val grupo = "Grupo " + "x".repeat(50_000)
        val canal = M3u.ler("#EXTINF:-1 group-title=\"$grupo\",$nome\nhttp://e.invalid/a.ts\n").single()
        assertTrue("nome com ${canal.nome.length} letras", canal.nome.length <= M3u.MAX_NOME)
        assertTrue("grupo com ${canal.grupo.length} letras", canal.grupo.length <= M3u.MAX_NOME)
        assertTrue(canal.nome.startsWith("Canal muito"))
        // O id continua o mesmo de antes (calculado com o nome inteiro): favoritos e bloqueios seguem valendo.
        assertEquals(IdCanal.estavel("", nome.trim(), grupo, "http://e.invalid/a.ts"), canal.id)
        assertTrue(canal.id.length < 100)

        val x = Xtream.lerCanais(sequenceOf(JSONObject().put("stream_id", 1).put("name", nome).put("epg_channel_id", "g".repeat(10_000))), conta).single()
        assertTrue(x.nome.length <= M3u.MAX_NOME)
        assertTrue("guia com ${x.guiaId.length} letras", x.guiaId.length <= M3u.MAX_NOME)
    }

    @Test fun corteNaoParteEmoji() {
        val nome = "a".repeat(M3u.MAX_NOME - 1) + "😀😀"
        val c = M3u.ler("#EXTINF:-1,$nome\nhttp://e.invalid/a.ts\n").single()
        assertTrue(c.nome.isNotEmpty() && !c.nome.last().isHighSurrogate())
    }

    /** Leitor que inventa os caracteres sem guardá-los: uma linha de [tamanho] letras sem fim de linha, e depois [resto]. */
    private class LinhaSemFim(private val tamanho: Long, resto: String) : Reader() {
        private var dados = 0L
        private val fim = resto.toCharArray()
        private var i = 0
        var lidos = 0L; private set
        override fun read(b: CharArray, off: Int, len: Int): Int {
            if (dados < tamanho) {
                val n = minOf(len.toLong(), tamanho - dados).toInt()
                b.fill('{', off, off + n); dados += n; lidos += n; return n
            }
            if (i >= fim.size) return -1
            val n = minOf(len, fim.size - i)
            System.arraycopy(fim, i, b, off, n); i += n; lidos += n; return n
        }
        override fun close() {}
    }

    @Test fun linhaGiganteEDescartadaSemVirarTexto() {
        // O JSON de um painel Xtream colado como M3U: uma linha de 30 MB. Antes o readLine montava a linha inteira (60 MB
        // de texto, e o dobro enquanto crescia): numa TV de 2 GB isso derruba o app por falta de memória.
        val resto = "\n#EXTINF:-1,Depois\nhttp://e.invalid/d.ts\n"
        val leitor = LinhaSemFim(30L * 1024 * 1024, resto)
        val linhas = M3u.linhas(leitor)
        val maior = linhas.maxOf { it.length }   // consome tudo
        assertTrue("linha de $maior letras", maior <= M3u.MAX_LINHA)
        assertEquals(30L * 1024 * 1024 + resto.length, leitor.lidos)

        val canais = M3u.ler(M3u.linhas(LinhaSemFim(5L * 1024 * 1024, "\n#EXTINF:-1,Depois\nhttp://e.invalid/d.ts\n")))
        assertEquals(listOf("Depois"), canais.map { it.nome })
    }

    @Test fun linhasComoAsDoReadLine() {
        val texto = "#EXTM3U\r\n#EXTINF:-1,A\r\nhttp://e.invalid/a.ts\rhttp://solta\n\n#EXTINF:-1,B\nhttp://e.invalid/b.ts"
        assertEquals(texto.lineSequence().filter { it.isNotEmpty() }.toList(), M3u.linhas(texto.reader()).filter { it.isNotEmpty() }.toList())
        assertEquals(M3u.ler(texto), M3u.ler(M3u.linhas(texto.reader())))
    }

    @Test fun cargaUsaOLeitorDeLinhasComTeto() {
        val fonte = CodeSource.file("PlayerCarga.kt").readText()
        assertTrue("PlayerCarga ainda lê a lista com readLine/lineSequence", "M3u.linhas(" in fonte && "lineSequence()" !in fonte && ".readLine()" !in fonte)
    }
}
