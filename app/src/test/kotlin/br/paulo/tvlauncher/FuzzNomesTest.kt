package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Series
import br.paulo.tvlauncher.player.VariantesCanal
import br.paulo.tvlauncher.player.Vod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * Teste de propriedade dos limpadores de nome (10/12/2026): nomes de provedor IPTV vêm bagunçados (prefixo de país,
 * ano, marcadores de qualidade, espaços duros, aspas, emoji). Semente fixa: a falha repete igual. Cada nome é montado
 * de pedaços sujos sorteados; as regras checadas valem para QUALQUER entrada: não lança, nunca devolve vazio para
 * nome que tem letra, e sem espaço nas pontas.
 */
class FuzzNomesTest {
    private val pedacos = listOf(
        "BR", "PT", "|", ":", "-", " - ", "(", ")", "[", "]", "2022", "1984", "1917", "  ", " ", " ", "​",
        "4K", "FHD", "HD", "SD", "UHD", "Globo", "SP", "ESPN", "+1", "A", "Ação", "é", "'", "\"", "&", "😀", "S01E02",
        "1x05", "Dublado", "LEG", "%", "\\", "/", "..", ",", "\t", "\n", "0", "٣", "日本",
    )

    private fun nome(r: Random): String = buildString { repeat(r.nextInt(0, 9)) { append(pedacos[r.nextInt(pedacos.size)]) } }

    private fun temLetra(s: String) = s.any { it.isLetterOrDigit() }

    @Test fun limpadoresNuncaLancamENuncaEsvaziam() {
        val r = Random(20261210)
        repeat(20_000) {
            val n = nome(r)
            val v = Vod.nomeLimpo(n)
            assertEquals("pontas: '$n' -> '$v'", v, v.trim())
            if (temLetra(n)) assertTrue("vazio: '$n'", v.isNotEmpty())
            val t = Vod.nomeTela(n, r.nextInt(1900, 2030))
            assertEquals("pontas tela: '$n' -> '$t'", t, t.trim())
            if (temLetra(n)) assertTrue("tela vazia: '$n'", t.isNotEmpty())
            val c = VariantesCanal.nomeLimpo(n)
            assertEquals("pontas canal: '$n' -> '$c'", c, c.trim())
            VariantesCanal.chave(n)
            val serie = nome(r)
            val curto = Series.tituloCurto(serie, n)
            assertEquals("pontas serie: '$serie' / '$n' -> '$curto'", curto, curto.trim())
            if (temLetra(n)) assertTrue("curto vazio: '$serie' / '$n'", curto.isNotEmpty())
        }
    }

    @Test fun chaveDeCanalIgnoraCaixaEEspacosRepetidos() {
        val r = Random(7)
        repeat(5_000) {
            val n = nome(r)
            assertEquals("'$n'", VariantesCanal.chave(n), VariantesCanal.chave(n.uppercase()))
            assertEquals("'$n'", VariantesCanal.chave(n), VariantesCanal.chave(" $n  "))
        }
    }
}
