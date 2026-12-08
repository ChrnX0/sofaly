package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O estado de "sem internet" da HOME mora em HomeOfflineState (refatoração G, 04/12/2026): a MainActivity não volta a
 * declarar esses campos soltos. Desde 08/12/2026 a pílula e o texto dela também moram lá.
 */
class HomeOfflineStateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val estado get() = CodeSource.file("HomeOfflineState.kt").readText()
    private val campos = listOf("vigiaRede", "semInternetDesde", "semInternetCruz")

    @Test fun aMainActivityNaoDeclaraOEstadoSemInternet() {
        val soltos = campos.filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("campos de sem internet na MainActivity (vão em HomeOfflineState): $soltos", emptyList<String>(), soltos)
        assertTrue(home.contains("internal val semRede = br.paulo.tvlauncher.home.HomeOfflineState()"))
        for (c in campos) assertTrue("$c em HomeOfflineState", Regex("""\bvar $c\b""").containsMatchIn(estado))
    }

    @Test fun aPilulaSemInternetMoraNoEstado() {
        val soltas = listOf("pilulaSemInternet", "semInternetPronta", "txtSemInternet").filter { Regex("""\b(?:var|val)\s+$it\b""").containsMatchIn(home) }
        assertEquals("pílula sem internet na MainActivity (vai em HomeOfflineState): $soltas", emptyList<String>(), soltas)
        assertTrue(Regex("""lateinit var pilula\b""").containsMatchIn(estado) && Regex("""lateinit var txt\b""").containsMatchIn(estado))
    }

    // Defeito de 08/12/2026: um post do NetworkCallback que roda depois do onPause rearmava o ciclo de 60 s com a HOME parada.
    @Test fun avaliarSemInternetNaoRodaComAHomeParada() {
        val f = CodeSource.file("HomeOffline.kt").readText()
        val corpo = f.substringAfter("fun MainActivity.avaliarSemInternet()").substringBefore("tarefaSemInternet, ")
        assertTrue("guarda com homeNaFrente em avaliarSemInternet", Regex("""if \(isDestroyed \|\| !homeNaFrente""").containsMatchIn(corpo))
    }
}
