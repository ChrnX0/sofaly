package br.paulo.tvlauncher.image

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ícones e banners que o Android decodifica para nós (PackageManager, ApplicationInfo, ResolveInfo, TvInputInfo...)
 * ocupam memória do NOSSO processo (refatoração G, etapa 5, 02/12/2026). Antes nenhum passava pela régua e o `leveza`
 * contava a HOME para menos. Este teste recusa a chamada crua fora de image/Images.kt: use `Images.systemIcon`,
 * `Images.systemBanner`, `Images.systemDefaultIcon` (fazem a mesma chamada e anotam no [ImageLedger]).
 */
class SystemIconsGateTest {
    private val proibido = Regex(
        """\.(loadIcon|loadBanner|loadLogo|loadUnbadgedIcon)\(""" +
            """|\b(getApplicationIcon|getApplicationBanner|getApplicationLogo|getActivityIcon|getActivityBanner|getActivityLogo""" +
            """|getUserBadgedIcon|getBadgedIcon|getDefaultActivityIcon)\(""" +
            """|\bdefaultActivityIcon\b""" +
            """|\bgetShortcutIconDrawable\(|\b(pm|packageManager)\.getDrawable\(""")

    /** Exceções, cada uma com o porquê: arquivo + um trecho da linha. */
    private class Excecao(val arquivo: String, val trecho: String, val porque: String)

    private val excecoes = listOf(
        Excecao("AllAppsScreen.kt", "host.loadBanner(",
            "AllAppsScreen.Host.loadBanner é a NOSSA interface (a MainActivity entrega o banner já anotado), não o Android"),
    )

    private fun arquivos() = CodeSource.all().filter { !it.invariantSeparatorsPath.endsWith("/image/Images.kt") }

    private fun achados(): List<Triple<String, Int, String>> = arquivos().flatMap { f ->
        f.readLines().mapIndexedNotNull { i, l ->
            val t = l.trimStart()
            if (t.startsWith("//") || t.startsWith("*")) null
            else if (proibido.containsMatchIn(l.substringBefore(" // "))) Triple(f.name, i + 1, l.trim()) else null
        }
    }.toList()

    @Test fun iconeDoSistemaPassaPelaRegua() {
        val crus = achados().filter { (arq, _, linha) -> excecoes.none { it.arquivo == arq && it.trecho in linha } }
        assertTrue("Ícone/banner do sistema sem a régua: use Images.systemIcon/systemBanner/systemDefaultIcon " +
            "(br.paulo.tvlauncher.image.Images), ou ponha a exceção com o porquê neste teste:\n" +
            crus.joinToString("\n") { "${it.first}:${it.second}: ${it.third}" }, crus.isEmpty())
    }

    @Test fun excecaoSemUsoSai() {
        val todos = achados()
        val velhas = excecoes.filter { e -> todos.none { (arq, _, linha) -> arq == e.arquivo && e.trecho in linha } }
        assertTrue("exceções que não acham mais nada (tire do teste): " + velhas.joinToString { "${it.arquivo} ${it.trecho}" }, velhas.isEmpty())
    }

    @Test fun osAjudantesEstaoEmUso() {
        val usos = arquivos().sumOf { f -> Regex("""Images\.system(Icon|Banner|DefaultIcon)\(""").findAll(f.readText()).count() }
        assertTrue("só $usos chamadas: o teste está lendo a pasta certa?", usos >= 20)
    }
}
