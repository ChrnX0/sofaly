package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O aviso dos módulos de área (TvNotice, no :core) só aparece se o app ligar o AvisoTv nele na partida do processo.
 * Sem essa linha nada quebra na compilação: os avisos dos módulos sumiriam calados. Por isso o teste lê o código.
 */
class TvNoticeWiringTest {
    @Test fun appLigaOAvisoNoNucleo() {
        val app = CodeSource.file("LauncherApp.kt").readText()
        assertTrue("LauncherApp.onCreate liga o TvNotice", app.contains("TvNotice.display = AvisoTv.comoTvNotice"))
    }

    @Test fun nucleoNaoDependeDoApp() {
        val core = CodeSource.file("TvNotice.kt").readText()
        assertTrue("TvNotice mora no :core", CodeSource.file("TvNotice.kt").path.replace('\\', '/').contains("/core/src/main/"))
        val codigo = core.lines().map { it.trim() }.filterNot { it.startsWith("*") || it.startsWith("/*") || it.startsWith("//") }
        assertTrue("sem AvisoTv no código do :core (só nos comentários)", codigo.none { it.contains("AvisoTv") })
    }

    /**
     * As palavras que saem do app (registro do painel, 409 do webhook do recado, resposta do adb) são as de antes da
     * refatoração, em português, iguais aos nomes do AvisoTv.Resultado. Revisão, 30/11/2026: o #751 trocou para
     * "shown"/"dropped" sem querer, ao usar o nome do enum.
     */
    @Test fun palavrasDoResultadoSaoAsDeSempre() {
        assertEquals(listOf("mostrado", "guardado", "descartado", "sem_acessibilidade"), TvNotice.Result.entries.map { it.word })
        assertEquals(AvisoTv.Resultado.entries.map { it.name.lowercase() }, TvNotice.Result.entries.map { it.word })
        // Revisão, 30/11/2026: o CHUVA do adb ainda respondia "(SHOWN)" porque AvisoChuva/AvisoTemperatura interpolavam o enum.
        val fora = listOf("panel/PainelExtras.kt", "panel/PainelWeb.kt", "ControleShizukuReceiver.kt", "network/UnifiCliente.kt",
            "weather/AvisoChuva.kt", "weather/AvisoTemperatura.kt", "alarm/AlarmeGarantia.kt")
            .flatMap { CodeSource.file(it.substringAfterLast('/')).readLines() }
        assertTrue("ninguém manda o nome em inglês do TvNotice.Result para fora",
            fora.none { Regex("""(TvNotice\.show|simular)\(.*\)\.name\.lowercase\(\)""").containsMatchIn(it) })
        assertTrue("o resultado entra no texto pela palavra (r.word), nunca pelo enum cru",
            fora.none { Regex("""\$\{?r\}?(?![\w.])""").containsMatchIn(it) })
    }
}
