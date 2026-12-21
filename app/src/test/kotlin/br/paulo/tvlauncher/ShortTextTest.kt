package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.ContaIptv
import br.paulo.tvlauncher.player.M3u
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.TimeZone

/**
 * Nomes com emoji e RTL (Depuração, 04/12/2026): `take(n)` partia o emoji ao meio e o pedaço solto virava quadradinho
 * na tela, "?" no UTF-8 e nome de arquivo inválido no pendrive; um U+202E sem fechamento num nome de canal virava o resto
 * da linha ao contrário.
 */
class ShortTextTest {
    private val emoji = "📺"   // 📺, duas unidades UTF-16
    private fun semSurrogateSolto(s: String) = s.indices.none { i ->
        val c = s[i]
        (c.isHighSurrogate() && (i + 1 >= s.length || !s[i + 1].isLowSurrogate())) ||
            (c.isLowSurrogate() && (i == 0 || !s[i - 1].isHighSurrogate()))
    }
    private fun utf8IdaEVolta(s: String) = String(s.toByteArray(Charsets.UTF_8), Charsets.UTF_8)

    @Test fun cortaSemPartirEmoji() {
        val nome = "a".repeat(39) + emoji + "b"
        // controle: o take antigo deixa meio emoji, que o UTF-8 troca por "?"
        val antigo = nome.take(40)
        assertFalse(semSurrogateSolto(antigo))
        assertNotEquals(antigo, utf8IdaEVolta(antigo))
        val novo = nome.takeSafe(40)
        assertEquals("a".repeat(39), novo)
        assertEquals(novo, utf8IdaEVolta(novo))
        assertEquals("a".repeat(39) + emoji, nome.takeSafe(41))   // cabe inteiro: fica
        assertEquals("curto", "curto".takeSafe(40))
        assertEquals("", "abc".takeSafe(0))
    }

    @Test fun naoDeixaZwjPenduradoNoFim() {
        val familia = "👨‍👩‍👧"   // 👨‍👩‍👧
        val s = "ab$familia"
        val c = s.takeSafe(5)   // "ab" + 👨 + ZWJ
        assertEquals("ab👨", c)
        assertTrue(semSurrogateSolto(s.takeSafe(6)))
    }

    @Test fun limpaControleDeDirecaoESurrogateSoltoMasGuardaArabe() {
        val rlo = "Canal ‮ABC"
        assertEquals("Canal ABC", ShortText.clean(rlo))
        assertEquals("x⁧y⁩z".let { ShortText.clean(it) }, "xyz")
        assertEquals("ab", ShortText.clean("a\uD83Db"))          // \ud83d solto de um JSON quebrado
        assertEquals("a\uDCFAb".let { ShortText.clean(it) }, "ab")
        val arabe = "قناة‏ الجزيرة $emoji"            // RLM é legítimo e fica
        assertEquals(arabe, ShortText.clean(arabe))
        assertEquals("Canal", ShortText.name("Canal ‮" + "x".repeat(50), 5))
    }

    @Test fun listaM3uComEmojiNoLimiteERloNoNome() {
        val longo = "n".repeat(M3u.MAX_NOME - 1) + emoji + "fim"
        val lista = "#EXTM3U\n" +
            "#EXTINF:-1 group-title=\"Esportes ‮\",$longo\nhttp://exemplo.invalid/1.ts\n" +
            "#EXTINF:-1,Canal ‮ABC\nhttp://exemplo.invalid/2.ts\n"
        val canais = M3u.ler(lista)
        assertEquals(2, canais.size)
        for (c in canais) {
            assertTrue(c.nome, semSurrogateSolto(c.nome) && semSurrogateSolto(c.grupo))
            assertTrue(c.nome, c.nome.none { ShortText.ehControleBidi(it) } && c.grupo.none { ShortText.ehControleBidi(it) })
        }
        assertEquals("n".repeat(M3u.MAX_NOME - 1), canais[0].nome)
        assertEquals("Canal ABC", canais[1].nome)
    }

    @Test fun monogramaNaoPartePrimeiraLetra() {
        assertEquals(emoji, ShortText.first(emoji + "Ana"))
        assertEquals("A", ShortText.first("Ana"))
        assertEquals("", ShortText.first(""))
        val ini = br.paulo.tvlauncher.listen.CapaOuvir.iniciais("a${emoji}b")
        assertTrue(ini, semSurrogateSolto(ini))
        assertEquals("AC", br.paulo.tvlauncher.listen.CapaOuvir.iniciais("Ana Clara"))
        assertEquals("NO", br.paulo.tvlauncher.listen.CapaOuvir.iniciais("Rádio Nova"))   // "rádio" é palavra vazia
    }

    @Test fun pilulaDeVencimentoComEmojiNoCorte() {
        val agora = 1_800_000_000_000L
        val nome = "x".repeat(23) + emoji + "Play"
        val aviso = ContaIptv.avisoVencimento(listOf(nome to agora / 1000 + 2 * 86_400), agora, TimeZone.getTimeZone("UTC"))!!
        assertTrue(aviso, semSurrogateSolto(aviso))
        assertTrue(aviso, aviso.startsWith("x".repeat(23) + " "))
    }

    /**
     * Portão: nome/título que alguém vai ler não se corta com `take(n)` nas fontes do app. Exceções com motivo:
     * NomeNo (só a-z0-9 depois do filtro) e LeitorNomes (corta num índice achado no próprio texto, não num tamanho).
     */
    @Test fun portaoSemTakeEmNome() {
        val raiz = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "settings.gradle.kts").exists() }
        val excecoes = setOf("NomeNo.kt", "LeitorNomes.kt", "ShortText.kt")
        val padrao = Regex("""\b(nome|titulo|title|name|rotulo|label|descricao|artista|episodio)\??\.take\((\d+|[A-Z_]+)\)""")
        val achados = listOf("core/src/main", "modules", "app/src/main").flatMap { d ->
            File(raiz, d).walkTopDown().filter { it.isFile && it.extension == "kt" && "/src/test/" !in it.path && it.name !in excecoes }
                .flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (padrao.containsMatchIn(l)) "${f.name}:${i + 1}: ${l.trim()}" else null } }
                .toList()
        }
        assertTrue("use takeSafe/ShortText.name:\n" + achados.joinToString("\n"), achados.isEmpty())
    }
}
