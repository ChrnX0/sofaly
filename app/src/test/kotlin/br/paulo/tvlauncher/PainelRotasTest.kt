package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Toda rota "/api/..." que o painel web chama (JS e HTML em assets/painel) tem quem a atenda no código da TV (Sofy, 04/12/2026).
 * Motivo: botão que chama rota apagada ou renomeada só mostra erro 404 na hora do clique, e nenhum teste de tela
 * (o painel roda contra uma TV de mentira) enxerga isso. Confere por texto: a rota inteira aparece entre aspas em algum
 * .kt, ou, nos roteadores por prefixo (addons, cast, companion, storage, extras, extras/ideias), o resto do caminho aparece
 * entre aspas. Não prova o que a rota faz; prova que ela existe.
 */
class PainelRotasTest {
    private val painel: File = listOf("src/main/assets/painel", "app/src/main/assets/painel").map(::File).first { it.isDirectory }
    private val codigo: String by lazy { CodeSource.all().joinToString("\n") { it.readText() } }

    // Prefixos em que o roteador recebe só o resto do caminho (PanelRoutes.kt: removePrefix).
    private val prefixos = listOf("/api/extras/ideias/", "/api/extras/", "/api/addons/", "/api/cast/", "/api/companion/", "/api/storage/")

    private fun rotasDoPainel(): Set<String> {
        val achadas = sortedSetOf<String>()
        val re = Regex("""["'`](/api/[A-Za-z0-9_/.-]+)""")
        painel.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith("i18n-") && (it.extension == "js" || it.extension == "html") }
            .forEach { f -> re.findAll(f.readText()).forEach { achadas += it.groupValues[1].trimEnd('/') } }
        return achadas
    }

    private fun existe(rota: String): Boolean {
        if (codigo.contains("\"$rota\"") || codigo.contains("\"$rota/")) return true
        val p = prefixos.firstOrNull { rota.startsWith(it) } ?: return false
        val resto = rota.removePrefix(p)
        return codigo.contains("\"$resto\"") || codigo.contains("\"$resto/") || codigo.contains("\"/$resto\"") || codigo.contains("\"/$resto/")
    }

    @Test fun todaRotaQueOPainelChamaTemAtendente() {
        val rotas = rotasDoPainel()
        assertTrue("o painel não chama nenhuma rota /api? o leitor quebrou (${painel.path})", rotas.size > 100)
        val sem = rotas.filterNot(::existe)
        assertTrue("rota chamada pelo painel e sem atendente no código da TV: $sem", sem.isEmpty())
    }
}
