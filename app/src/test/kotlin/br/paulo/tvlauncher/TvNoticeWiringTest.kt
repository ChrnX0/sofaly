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
        assertEquals(listOf("mostrado", "guardado", "descartado", "sem_acessibilidade", "segurado"), TvNotice.Result.entries.map { it.word })
        assertEquals(AvisoTv.Resultado.entries.map { it.name.lowercase() }, TvNotice.Result.entries.map { it.word })
        // Revisão, 30/11/2026: o CHUVA do adb ainda respondia "(SHOWN)" porque AvisoChuva/AvisoTemperatura interpolavam o enum.
        val fora = listOf("panel/PainelExtras.kt", "panel/PainelWeb.kt", "panel/PanelScreen.kt", "ControleShizukuReceiver.kt", "network/UnifiCliente.kt",
            "weather/AvisoChuva.kt", "weather/AvisoTemperatura.kt", "alarm/AlarmeGarantia.kt", "settings/ComandosExtras.kt")
            .map { CodeSource.file(it.substringAfterLast('/')).readText() }
        // A chamada pode ocupar várias linhas e ter parênteses dentro (até 3 níveis): "recado_foto" do adb ainda
        // respondia "SHOWN" com RecadoImagem.mostrar(...)?.name (Revisão, 01/12/2026).
        val p1 = """\((?:[^()])*\)"""
        val p2 = """\((?:[^()]|$p1)*\)"""
        val p3 = """\((?:[^()]|$p2)*\)"""
        val chamada = Regex("""(TvNotice\.show|RecadoImagem\.mostrar|simular)$p3\s*\??\.name\b""")
        assertTrue("ninguém manda o nome em inglês do TvNotice.Result para fora", fora.none { chamada.containsMatchIn(it) })
        assertTrue("a regra pega a chamada em várias linhas", chamada.containsMatchIn(
            "RecadoImagem.mostrar(ctx, t, f.readBytes(),\n    if (i.hasExtra(\"s\")) 1 else null)?.name ?: \"x\""))
        assertTrue("o resultado entra no texto pela palavra (r.word), nunca pelo enum cru",
            fora.none { t -> t.lines().any { Regex("""\$\{?r\}?(?![\w.])""").containsMatchIn(it) } })
    }
}
