package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caça 27/11/2026: o painel mandava a pessoa às "Configurações do launcher" (palavra que ninguém vê na TV) e a caminhos
 * que mudaram com as portas das Configurações ("Conta", "Sistema › Confirmações", "Sistema › Shell"). Cada texto do
 * painel que ensina um caminho na TV tem de usar os nomes que a TV mostra NA MESMA LÍNGUA (res/values-<l>), em pt e
 * nas 26 traduções. Monta o caminho com os textos da própria TV, como o CaminhoNaTvTest do celular.
 */
class PainelCaminhosNaTvTest {
    private val LINGUAS = listOf("en", "es", "fr", "de", "it", "pl", "ru", "tr", "ar", "hi", "id", "ja", "ko", "zh",
        "nl", "sv", "da", "nb", "fi", "cs", "el", "hu", "ro", "uk", "vi", "th")
    private val raiz = listOf(File("."), File("..")).first { File(it, "app/src/main/assets/painel").isDirectory }
    private val painel = File(raiz, "app/src/main/assets/painel")

    private fun pastaTv(l: String) = when (l) { "pt" -> "values-pt"; "en" -> "values"; "id" -> "values-in"; "zh" -> "values-zh-rCN"; else -> "values-$l" }

    private fun textosTv(l: String): Map<String, String> {
        val f = DocumentBuilderFactory.newInstance()
        return File(raiz, "app/src/main/res/${pastaTv(l)}").listFiles { a -> a.name.endsWith(".xml") }.orEmpty().flatMap { arq ->
            val doc = runCatching { f.newDocumentBuilder().parse(arq) }.getOrNull() ?: return@flatMap emptyList()
            val nos = doc.getElementsByTagName("string")
            (0 until nos.length).map { nos.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'") }
        }.toMap()
    }

    /** Os caminhos que o painel ensina, com os nomes da TV na língua [l]. */
    private fun caminhos(l: String): Map<String, String> {
        val t = textosTv(l)
        fun c(vararg k: String) = k.joinToString(" › ") { t[it] ?: error("a TV não tem $it em ${pastaTv(l)}") }
        val shell = (t["cfg_sec_shizuku"] ?: error("sem cfg_sec_shizuku")).replace(Regex("""\s*[（(][^（()）]*[)）]\s*$"""), "")
        return mapOf(
            "remoto" to c("cfg_titulo", "cfg3_porta_casa_rede", "cl_aba_remoto"),
            "foto" to c("cfg_titulo", "cl_aba_conta", "fp_linha"),
            "confirmacoes" to c("cfg_titulo", "cl_aba_sistema", "cfg2_aba_avancado", "cl_sec_confirmacoes"),
            "shell" to c("cfg_titulo", "cl_aba_sistema", "cfg2_aba_avancado") + " › " + shell,
            "ajudar" to c("cfg_titulo", "cl_aba_sistema", "smem_titulo", "hoh_title_short"),
        )
    }

    /** As frases do painel (chave em português) e o caminho que cada uma ensina. */
    private val frases: Map<String, String> by lazy {
        val pt = caminhos("pt")
        mapOf(
            "Digite o PIN do painel. Ele é definido na TV, em ${pt["remoto"]}." to "remoto",
            "Não consegui falar com a TV. Confira se ela está ligada e se o painel está ligado na TV, em ${pt["remoto"]}." to "remoto",
            "Para usar a foto da conta Google, abra na TV: ${pt["foto"]}." to "foto",
            "painel desligado. Religue na TV, em ${pt["remoto"]}." to "remoto",
            "PIN errado demais: o painel foi desligado. Religue na TV, em ${pt["remoto"]}." to "remoto",
            "bloqueado na TV (${pt["confirmacoes"]})" to "confirmacoes",
            "o acesso avançado do Sofaly não está ligado (${pt["shell"]})" to "shell",
            "Na própria TV, também foi aceito contar como foram os consertos: o modelo da TV, o que quebrou e o que consertou, " +
                "sem dizer de qual casa. Tudo o que vai hoje aparece na TV, em ${pt["ajudar"]}." to "ajudar",
        )
    }

    private val fontes = listOf("app/src/main/assets/painel/index.html", "app/src/main/assets/painel/app.js",
        "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PanelLive.kt", "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PanelDevices.kt",
        "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PanelPasskeys.kt", "modules/system/src/main/kotlin/br/paulo/tvlauncher/mcp/PedidoIa.kt",
        "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PainelApps.kt", "modules/system/src/main/kotlin/br/paulo/tvlauncher/mcp/McpTextos.kt")

    @Test fun asFrasesEstaoNoPainelComOCaminhoDaTv() {
        val tudo = fontes.joinToString("\n") { File(raiz, it).readText() }.replace(Regex("""\s+"""), " ")
        for (f in frases.keys) assertTrue("o painel não mostra: $f", f.replace(Regex("""\s+"""), " ") in tudo)
    }

    @Test fun nenhumTextoMandaParaAsConfiguracoesDoLauncher() {
        for (arq in fontes) {
            val linhas = File(raiz, arq).readLines().filter { "Configurações do launcher" in it && !it.trimStart().startsWith("//") && !it.trimStart().startsWith("*") }
            assertEquals("$arq ainda manda a pessoa às \"Configurações do launcher\"", emptyList<String>(), linhas)
        }
    }

    @Test fun cadaLinguaUsaOsNomesDaTvNaMesmaLingua() {
        for (l in LINGUAS) {
            val linhas = File(painel, "i18n-$l.js").readLines()
            val cam = caminhos(l)
            for ((frase, qual) in frases) {
                val linha = linhas.singleOrNull { it.startsWith("\"$frase\":") } ?: error("i18n-$l.js sem a frase: $frase")
                val traducao = linha.substringAfter("\":")
                assertTrue("i18n-$l.js: \"$frase\" não traz o caminho da TV em $l (${cam[qual]}): $traducao", cam.getValue(qual) in traducao)
            }
        }
    }

    /**
     * O contrário (revisão do PR 7): a TV manda ao cartão do painel pelo nome do cartão (fp_sem_google). O cartão
     * "Foto do perfil" virou "Perfis da TV"; cada língua da TV tem de citar o título que o painel mostra nela.
     */
    @Test fun aTvCitaOCartaoDePerfisComONomeDoPainel() {
        val cartao = "Perfis da TV"
        assertTrue("o painel não tem mais o cartão \"$cartao\"", "<h2>$cartao</h2>" in File(painel, "index.html").readText())
        assertTrue("values-pt/fp_sem_google não cita \"$cartao\"", cartao in textosTv("pt").getValue("fp_sem_google"))
        for (l in LINGUAS) {
            val linha = File(painel, "i18n-$l.js").readLines().single { it.startsWith("\"$cartao\":") }
            val nome = linha.substringAfter("\":\"").substringBeforeLast("\"")
            val texto = textosTv(l)["fp_sem_google"] ?: error("${pastaTv(l)} sem fp_sem_google")
            assertTrue("${pastaTv(l)}/fp_sem_google não cita o cartão do painel ($nome): $texto", nome in texto)
        }
    }

    /**
     * Caça 03/12/2026: o erro do ver_tela (que a IA repete para a pessoa) mandava a "Configurações > Sistema > Extras",
     * mas a chave VER_TELA mora no Acesso remoto (ExtrasAbas). Só em português: a IA traduz.
     */
    @Test fun verATelaMandaAoAcessoRemoto() {
        assertEquals(br.paulo.tvlauncher.settings.ExtrasAbas.Aba.REMOTO, br.paulo.tvlauncher.settings.ExtrasAbas.MAPA["VER_TELA"])
        val frase = "a opção 'Ver a tela pelo Claude' está desligada na TV (${caminhos("pt").getValue("remoto")})"
        for (arq in listOf("modules/ui/src/main/kotlin/br/paulo/tvlauncher/mcp/McpExtras.kt", "modules/ui/src/main/kotlin/br/paulo/tvlauncher/mcp/McpPoder2.kt"))
            assertTrue("$arq não manda ao Acesso remoto", frase in File(raiz, arq).readText())
    }

    /** Os nomes que o painel mostra na língua [l] (página e cartões), lidos do i18n-<l>.js (pt = a própria chave). */
    private fun nomePainel(l: String, pt: String): String {
        if (l == "pt") return pt
        val linha = File(painel, "i18n-$l.js").readLines().singleOrNull { it.startsWith("\"$pt\":") } ?: error("i18n-$l.js sem \"$pt\"")
        return linha.substringAfter("\":\"").substringBeforeLast("\"")
    }

    /**
     * Caça 03/12/2026: o painel mandava à "aba Claude", que não existe desde o painel v3. Cada frase cita a página e o
     * cartão do painel ("Acesso remoto › Login pela conta Google"), com os nomes que o painel mostra em cada língua.
     */
    @Test fun oPainelMandaAosCartoesDoAcessoRemoto() {
        val r = "Acesso remoto"; val mcp = "Claude pela internet (MCP)"; val g = "Login pela conta Google"; val ts = "Rede Tailscale"
        val frases = mapOf(
            "O acesso pela internet está desligado: ligue em $r › $mcp." to listOf(r, mcp),
            "Ligado, esperando o Tailscale criar o endereço (veja $r › $mcp)." to listOf(r, mcp),
            "falta o login Google da TV ($r › $g)" to listOf(r, g),
            "Funciona só pelo endereço do Tailscale (com cadeado). Ligue antes $r › $ts." to listOf(r, ts),
            "o endereço ainda não existe (ligue em $r › $mcp)" to listOf(r, mcp),
        )
        val fontesPainel = listOf("app/src/main/assets/painel/ia.js", "app/src/main/assets/painel/app.js", "app/src/main/assets/painel/chave.js",
            "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PanelRoutes.kt", "modules/ui/src/main/kotlin/br/paulo/tvlauncher/panel/PanelBackup.kt")
        val tudo = fontesPainel.joinToString("\n") { File(raiz, it).readText() }
        val html = File(painel, "index.html").readText()
        for (nome in listOf(mcp, g, ts)) assertTrue("o painel não tem mais o cartão \"$nome\"", "<h2>$nome</h2>" in html)
        for ((frase, nomes) in frases) {
            assertTrue("o painel não mostra: $frase", frase in tudo)
            for (l in LINGUAS) {
                val linha = File(painel, "i18n-$l.js").readLines().singleOrNull { it.startsWith("\"$frase\":") } ?: error("i18n-$l.js sem a frase: $frase")
                val caminho = nomes.joinToString(" › ") { nomePainel(l, it) }
                assertTrue("i18n-$l.js: \"$frase\" não cita $caminho: $linha", caminho in linha.substringAfter("\":"))
            }
        }
    }

    /**
     * Caça 03/12/2026 (o contrário): a TV mandava à "aba Claude" (drv_sem_google) e à "aba Fotos do protetor"
     * (fp_sem_foto). Cada língua cita a página e o cartão do painel com o nome que o painel mostra nela.
     */
    @Test fun aTvCitaOsCartoesDoPainelComONomeDoPainel() {
        val casos = mapOf("drv_sem_google" to listOf("Acesso remoto", "Login pela conta Google"),
            "fp_sem_foto" to listOf("TV e filmes", "Perfis da TV"))
        for (l in listOf("pt") + LINGUAS) for ((k, nomes) in casos) {
            val texto = textosTv(l)[k] ?: error("${pastaTv(l)} sem $k")
            val caminho = nomes.joinToString(" › ") { nomePainel(l, it) }
            assertTrue("${pastaTv(l)}/$k não cita $caminho: $texto", caminho in texto)
        }
    }

    /** Caminhos que mudaram com as portas e não podem voltar em nenhum texto (painel, servidor, ferramentas da IA). */
    @Test fun nenhumCaminhoVelhoNasFontes() {
        // "Sistema > Extras" e "aba Claude" (caça 03/12/2026): o Ver a tela mora no Acesso remoto e o painel não tem
        // mais a aba Claude desde o v3 (os cartões dela estão na página Acesso remoto).
        val velhos = listOf("Configurações › Sistema › Confirmações", "Configurações › Sistema › Shell)", "Configurações do launcher >",
            "Sistema > Extras", "aba Claude")
        // O código de todos os módulos (a Refatoração G move telas e servidores para :core e modules/*), não só :app e :system.
        val codigo = listOf(File(raiz, "app/src/main/kotlin"), File(raiz, "core/src/main/kotlin")) +
            File(raiz, "modules").listFiles().orEmpty().map { File(it, "src/main/kotlin") }.filter { it.isDirectory }
        val achados = (codigo + painel).flatMap { d -> d.walkTopDown().filter { it.isFile && it.extension in setOf("kt", "js", "html") && !it.name.startsWith("i18n-") }.toList() }
            .flatMap { f -> f.readLines().withIndex().filter { (_, l) -> velhos.any { it in l } && !l.trimStart().startsWith("//") && !l.trimStart().startsWith("*") }.map { "${f.name}:${it.index + 1}" } }
        assertEquals("caminho velho na TV", emptyList<String>(), achados)
    }
}
