package br.paulo.tvlauncher

import br.paulo.tvlauncher.settings.ConfigGroups
import br.paulo.tvlauncher.settings.Grupo
import br.paulo.tvlauncher.settings.HelpText
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Todo texto que manda a pessoa a "Configurações › …" usa um caminho que existe: o primeiro passo é um dos grupos do menu
 * (cfgg_g1 a g7) e o segundo, quando é uma linha conhecida, mora naquele grupo ([ConfigGroups]). Vale para a TV, o manual,
 * o celular, o painel e as frases do código, em todas as línguas. Antes (22/12/2026), avisos e manual mandavam às abas
 * antigas ("Sistema", "Tela inicial", "Acesso remoto"), que o menu em grupos não mostra.
 */
class CaminhosDeMenuTest {
    private val raiz = listOf(File("."), File("..")).first { File(it, "app/src/main/res/values").isDirectory }
    private val res = File(raiz, "app/src/main/res")
    private val painel = File(raiz, "app/src/main/assets/painel")
    private val grupos = (1..7).map { "cfgg_g$it" }
    private val passo = Regex("""\s*(?:›|>)\s*""")

    /** Textos que mandam a Configurações que não são as da Sofaly (do Android, do Claude ou do navegador). */
    private val deFora = setOf("cc_pronto_det", "observer_app_powerful_text", "sofy_help_remote_none")
    /** Mandam ao painel web aberto no celular: a aba de lá também se chama Configurações, com as seções dela. */
    private val doPainel = setOf("casa_sem_config")
    private val deForaPt = listOf("Conectores", "Aplicativos e conectores", "Privacidade", "Rede ›", "Apps", "Controles", "Bluetooth")

    private val linguas = res.listFiles { d -> File(d, "strings_ajuda.xml").isFile }!!.map { it.name }.sorted()

    private fun xml(pasta: File): Map<String, String> {
        val f = DocumentBuilderFactory.newInstance()
        return pasta.listFiles { a -> a.name.endsWith(".xml") }.orEmpty().flatMap { arq ->
            val nos = f.newDocumentBuilder().parse(arq).getElementsByTagName("string")
            (0 until nos.length).map { nos.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'") }
        }.toMap()
    }

    private val cache = HashMap<String, Map<String, String>>()
    private fun tv(pasta: String) = cache.getOrPut(pasta) { xml(File(res, pasta)) }
    private fun nome(pasta: String, chave: String) = tv(pasta)[chave] ?: tv("values").getValue(chave)

    /** Textos da TV mais o manual, como a tela os mostra (com as referências `{@…}` resolvidas). */
    private fun textosTv(pasta: String): Map<String, String> {
        val manual = HelpText.ler(File(raiz, "app/src/main/assets/${HelpText.arquivo(pasta)}").readText())
            .mapValues { (_, v) -> HelpText.referencias(v) { nome(pasta, it) } }
        return (tv(pasta) + manual).filterKeys { !it.startsWith("novidades") && !it.startsWith("roteiro") }
    }

    private fun textosCelular(pasta: String): Map<String, String> =
        File(raiz, "celular/src/main/res/$pasta").takeIf { File(it, "strings.xml").isFile }?.let { xml(it) }.orEmpty()

    /** Onde começa cada caminho "Configurações ›" do texto (o "Painel web › Configurações ›" é do painel, não da TV). */
    private fun inicios(texto: String, configuracoes: String): List<Int> =
        Regex(Regex.escape(configuracoes) + passo.pattern).findAll(texto)
            .filter { !texto.substring(0, it.range.first).trimEnd().let { antes -> antes.endsWith("›") } }
            .map { it.range.last + 1 }.toList()

    private fun grupoDoCaminho(resto: String, pasta: String): String? = grupos.firstOrNull { resto.startsWith(nome(pasta, it)) }

    @Test fun osCaminhosDosTextosDaTvEDoCelularExistemEmTodasAsLinguas() {
        val erros = ArrayList<String>()
        var lidos = 0
        for ((quem, textos) in listOf("tv" to ::textosTv, "celular" to ::textosCelular)) {
            val caminhos = ArrayList<Pair<String, String>>()   // chave -> grupo, lidos do inglês
            for ((chave, texto) in textos("values")) {
                if (chave in deFora || chave in doPainel) continue
                for (i in inicios(texto, nome("values", "cfg_titulo"))) {
                    val resto = texto.substring(i)
                    if (resto.startsWith("Network ")) continue   // a tela de rede do Android
                    val grupo = grupoDoCaminho(resto, "values")
                    if (grupo == null) { erros += "$quem/$chave: não há esse grupo no menu: ${resto.take(40)}"; continue }
                    caminhos += chave to grupo
                    val depois = passo.matchAt(resto, nome("values", grupo).length) ?: continue
                    val segundo = resto.substring(depois.range.last + 1)
                    val linhas = ConfigGroups.POR_TITULO.keys.filter { k -> tv("values")[k]?.let { segundo.startsWith(it) } == true }
                    val maior = linhas.maxOfOrNull { tv("values").getValue(it).length } ?: continue
                    val onde = linhas.filter { tv("values").getValue(it).length == maior }.map { ConfigGroups.POR_TITULO.getValue(it) }.toSet()
                    if (Grupo.entries[grupos.indexOf(grupo)] !in onde) erros += "$quem/$chave: “${segundo.take(30)}” mora em $onde"
                }
            }
            lidos += caminhos.size
            for (pasta in linguas) {
                val t = textos(pasta)
                for ((chave, grupo) in caminhos) {
                    val texto = t[chave] ?: continue
                    val esperado = Regex(passo.pattern + "［?" + Regex.escape(nome(pasta, grupo)))
                    if (!esperado.containsMatchIn(texto)) erros += "$pasta $quem/$chave: falta “› ${nome(pasta, grupo)}”"
                }
            }
        }
        assertTrue("li poucos caminhos: $lidos", lidos >= 50)
        assertEquals("caminhos que não existem no menu", "", erros.joinToString("\n"))
    }

    @Test fun osCaminhosDoPainelEDoCodigoExistemEmTodasAsLinguas() {
        val erros = ArrayList<String>()
        val pt = nome("values-pt", "cfg_titulo")
        fun conferir(onde: String, texto: String) {
            for (i in inicios(texto, pt)) {
                val resto = texto.substring(i)
                if (deForaPt.any { resto.startsWith(it) }) continue
                if (grupoDoCaminho(resto, "values-pt") == null) erros += "$onde: não há esse grupo no menu: ${resto.take(40)}"
            }
        }
        val comentarioNoFim = Regex("""\s{2,}//.*$""")
        // As frases em português que o código e a página mostram (sem os comentários).
        val pastas = listOf(File(raiz, "app/src/main/kotlin"), File(raiz, "core/src/main/kotlin"), painel) +
            File(raiz, "modules").listFiles().orEmpty().map { File(it, "src/main/kotlin") }.filter { it.isDirectory }
        for (f in pastas.flatMap { it.walkTopDown().toList() }) {
            if (!f.isFile || f.extension !in setOf("kt", "js", "html") || f.name.startsWith("i18n")) continue
            f.readLines().forEachIndexed { n, linha ->
                val t = linha.trimStart()
                if (!t.startsWith("//") && !t.startsWith("*") && !t.startsWith("/*") && !t.startsWith("<!--")) conferir("${f.name}:${n + 1}", linha.replace(comentarioNoFim, ""))
            }
        }
        // As traduções do painel: a frase com caminho cita o mesmo grupo, com o nome que a TV mostra naquela língua.
        val par = Regex("""^(?:\[)?"((?:[^"\\]|\\.)*)"\s*[:,]\s*"((?:[^"\\]|\\.)*)"""")
        for (arq in painel.listFiles { a -> a.name.startsWith("i18n-") }!!) {
            val l = arq.name.removePrefix("i18n-").removeSuffix(".js")
            val pasta = when (l) { "en" -> "values"; "id" -> "values-in"; "zh" -> "values-zh-rCN"; else -> "values-$l" }
            for (linha in arq.readLines()) {
                val m = par.find(linha) ?: continue
                val (chave, traducao) = m.destructured
                for (i in inicios(chave, pt)) {
                    val grupo = grupoDoCaminho(chave.substring(i), "values-pt") ?: continue
                    val esperado = Regex(passo.pattern + "［?" + Regex.escape(nome(pasta, grupo)))
                    if (!esperado.containsMatchIn(traducao)) erros += "${arq.name}: falta “› ${nome(pasta, grupo)}” em $chave"
                }
            }
        }
        assertEquals("caminhos que não existem no menu", "", erros.joinToString("\n"))
    }

    /** `{@nome}` do manual aponta sempre para um texto que existe. */
    @Test fun referenciasDoManualExistem() {
        for (pasta in linguas) for (m in Regex("""\{@(\w+)\}""").findAll(File(raiz, "app/src/main/assets/${HelpText.arquivo(pasta)}").readText()))
            assertTrue("$pasta cita {@${m.groupValues[1]}}, que não existe", m.groupValues[1] in tv("values"))
    }
}
