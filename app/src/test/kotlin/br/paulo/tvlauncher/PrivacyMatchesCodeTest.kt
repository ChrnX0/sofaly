package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * A política de privacidade (site/privacy.html) e a tela de consentimento da TV ("Ajudar outras casas") têm de dizer o
 * que o código faz. Em 27/11/2026 a tela dizia que "seus apps" nunca saem, mas as lições compartilhadas mandam o pacote e a
 * versão dos apps que travaram; e a política dizia "não há telemetria" sem ressalva. Este teste amarra os números e as
 * promessas aos valores do código (servidor e TV), para a próxima mudança de um lado quebrar aqui.
 */
class PrivacyMatchesCodeTest {
    private val repo = generateSequence(CodeSource.root.absoluteFile) { it.parentFile }.first { File(it, "server/api/src").isDirectory }
    private val privacy = File(repo, "site/privacy.html").readText()
    private fun js(name: String) = File(repo, "server/api/src/$name").readText()
    private fun const(src: String, name: String) =
        Regex("""export const $name = (\d+);""").find(src)?.groupValues?.get(1)?.toInt() ?: error("$name não achado")

    @Test fun numerosDaPoliticaIguaisAoServidor() {
        val community = js("community.js"); val fleet = js("fleet.js")
        val minHomes = const(community, "MIN_HOMES"); val window = const(community, "WINDOW_DAYS")
        val keep = const(fleet, "KEEP_DAYS"); val maxMin = const(fleet, "MAX_MIN_HOMES")
        for (t in listOf("after $minHomes different homes report it within $window days", "erased after those $window days",
                "Rows are erased after $keep days", "rising to $maxMin",
                "depois que $minHomes casas diferentes a mandam em $window dias", "apagadas depois de $keep dias", "subindo até $maxMin")) {
            assertTrue("site/privacy.html deveria dizer \"$t\"", t in privacy)
        }
    }

    @Test fun telemetriaSoComOSimDaPessoa() {
        assertTrue(privacy.contains("no analytics or telemetry unless you turn on “Help other homes”"))
        assertTrue(privacy.contains("nem telemetria, a não ser que você ligue “Ajudar outras casas”"))
        assertTrue("a política não pode dizer \"não há telemetria\" sem ressalva", !privacy.contains("There are no analytics or telemetry, and"))
    }

    /** As lições mandam "pkg": a tela do consentimento tem de pôr o nome dos apps em "O que vai", em cada língua. */
    @Test fun telaDoConsentimentoContaQueOsAppsVao() {
        assertTrue(CodeSource.file("SofyShare.kt").readText().contains(".put(\"pkg\", it.pkg)"))
        val res = File(CodeSource.root, "../../../../res").normalize()
        val pastas = res.listFiles { d -> d.name.startsWith("values") && File(d, "strings_help_homes.xml").isFile }.orEmpty()
        assertTrue(pastas.size >= 20)
        for (p in pastas) {
            val xml = File(p, "strings_help_homes.xml").readText()
            val vai = Regex("""name="hoh_goes_list">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL).find(xml)!!.groupValues[1]
            assertTrue("${p.name}: \"O que vai\" precisa de 5 itens (com os apps que travaram)", Regex("<item>").findAll(vai).count() == 5)
        }
        val en = File(res, "values/strings_help_homes.xml").readText()
        assertTrue(en.contains("<item>Name and version of apps that crashed or got slow</item>"))
        assertTrue(!en.contains("<item>Your apps and what you type</item>"))
    }

    /**
     * 04/12/2026 (Sofy, privacidade x código): o que sai do aparelho para terceiros e a política não dizia (IA da Sofy com a
     * chave do dono e o texto das telas, certificado público do painel, cotações, alertas oficiais, navegador, YouTube).
     * Cada promessa nova fica amarrada ao trecho do código que a causa: se o código deixar de fazer ou passar a fazer
     * outra coisa, o teste chama quem muda para ajustar a política.
     */
    /** O TV fala direto com o servidor de cada add-on (AddonsTv: catálogo, ficha, fontes, legendas): a política tem de dizer isso. */
    @Test fun politicaDizQueAddonsSaoServidoresDeTerceiros() {
        assertTrue(CodeSource.file("AddonsTv.kt").readText().contains("AddonsProtocolo.url(a.base, \"subtitles\""))
        assertTrue(privacy.contains("the TV talks straight to each add-on's own server"))
        assertTrue(privacy.contains("a TV fala direto com o servidor de cada add-on"))
    }

    @Test fun politicaDizOQueSaiParaTerceirosQueOCodigoFaz() {
        fun fonte(vararg partes: String) = partes.joinToString("\n") { File(repo, it).readText() }
        val codigo = fonte("modules/ui/src/main/kotlin/br/paulo/tvlauncher/home/HomeCardsTv.kt",
            "core/src/main/kotlin/br/paulo/tvlauncher/web/BrowserRules.kt", "core/src/main/kotlin/br/paulo/tvlauncher/web/LiveChannels.kt",
            "core/src/main/kotlin/br/paulo/tvlauncher/weather/OfficialAlerts.kt", "modules/system/src/main/kotlin/br/paulo/tvlauncher/panel/PublicCertificate.kt")
        val pares = listOf("api.frankfurter.dev" to "Frankfurter", "duckduckgo.com" to "DuckDuckGo", "youtube.com/embed" to "YouTube",
            "apiprevmet3.inmet.gov.br" to "INMET", "api.weather.gov" to "National Weather Service", "lan.sofaly.tv" to "lan.sofaly.tv")
        for ((trecho, nome) in pares) {
            assertTrue("o código ainda usa $trecho: confira a política", trecho in codigo)
            assertTrue("a política (inglês) precisa nomear $nome", nome in privacy)
        }
        for (nome in listOf("Frankfurter", "DuckDuckGo", "YouTube", "INMET", "Serviço Nacional de Meteorologia dos EUA", "lan.sofaly.tv"))
            assertTrue("a política (português) precisa nomear $nome", nome in privacy)
        // IA da Sofy: a política lista os provedores de fábrica e diz que o texto das telas pode ir.
        for (p in br.paulo.tvlauncher.observer.SofyAiRules.Provider.entries.filter { it.base.isNotEmpty() })
            assertTrue("a política precisa citar o provedor de IA ${p.code}", p.code.replaceFirstChar { it.uppercase() }.replace("Openai", "OpenAI").replace("Openrouter", "OpenRouter") in privacy)
        assertTrue(privacy.contains("the text on screen of the home screen"))
        assertTrue(privacy.contains("o texto na tela da tela inicial"))
        assertTrue("a política tem de dizer que a IA só lê texto mascarado, como o SofyPrivacy faz",
            privacy.contains("everything that is not Sofaly's own wording is masked") && privacy.contains("tudo o que não é texto da própria Sofaly é mascarado"))
        assertTrue(!privacy.contains("can include what those screens show") && !privacy.contains("Esse texto pode incluir o que essas telas mostram"))
        assertTrue(privacy.contains("Sofaly's servers never see it") && privacy.contains("os servidores da Sofaly nunca o veem"))
    }
}
