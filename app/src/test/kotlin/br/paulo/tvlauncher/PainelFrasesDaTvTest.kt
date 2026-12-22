package br.paulo.tvlauncher

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Toda frase de erro ou de estado que a TV manda ao painel tem tradução (i18n-*.js): chave exata em T ou padrão em P.
 * Antes (22/12/2026), os erros do roteador, da Casa, dos compartilhamentos de rede e de várias rotas apareciam em
 * português no painel em qualquer língua. Confere pelo inglês; o PainelI18nTest garante que as outras 25 têm o mesmo.
 * Frase nova: acrescente a tradução nos 26 arquivos. Se ela nunca chega à tela (protocolo, registro), ponha em [internas].
 */
class PainelFrasesDaTvTest {
    private val raiz = listOf(File("."), File("..")).first { File(it, "app/src/main/assets/painel").isDirectory }

    /** Arquivos de protocolo: o que eles lançam vai para o programa do outro lado (WebDAV, MTP, UPnP), não para a página. */
    private val protocolo = listOf("DavLogica", "Mtp", "Upnp", "Ssdp", "PainelHttp", "OrigemTunel", "PanelStream", "PainelDav",
        "ConectorWindows", "PainelTls")

    private val internas = setOf(
        "chunk inválido", "tipo: contagem, lembrete, servico ou moedas", "senha: o PIN do painel", "sem arte", "sem capa",
        "WebSocket inválido", "falta voice", "7: na tela",
        "sem certificado", "só lendo o certificado", "certificado diferente do confirmado", "diferente do confirmado",
        "não somos servidor", "7.7.7.7", "não respondeu", "não consegui falar", "TV no roteador: 7", "MAC da TV visto pelo roteador: \${mac ?:",
        "ok: sinal 7 dBm, rádio 7, canal 7, 7/7 Mbps, nota 7", "aparelhos: resposta estranha", "eventos: resposta estranha",
    )

    private val literal = Regex(""""((?:[^"\\\n]|\\.)*)"""")
    private val chamada = Regex(
        """(?:\b(?:erro|Erro|ErroHttp|Falha|recusa|Recusa|ErroDisco)\s*\(\s*(?:\d+\s*,\s*|HTTP_\w+\s*,\s*)?|""" +
            """\b(?:error|require|check)\([^"\n]*?\{\s*|put\("(?:erro|detalhe|aviso|motivo|mensagem|msg)",\s*|""" +
            """"(?:erro|detalhe|aviso|motivo|mensagem|msg)"\s+to\s+|detalhe\w*\s*=\s*|IOException\(|""" +
            """IllegalStateException\(|IllegalArgumentException\()""" + literal.pattern)
    private val interpolacao = Regex("""\$\{[^}]*\}|\$\w+""")
    private val comentarioNoFim = Regex("""\s{2,}//.*$""")

    private fun arquivos(): List<File> {
        val pastas = File(raiz, "modules").listFiles().orEmpty()
            .map { File(it, "src/main/kotlin/br/paulo/tvlauncher") }.filter { it.isDirectory }
        return pastas.flatMap { it.walkTopDown().filter { f -> f.extension == "kt" }.toList() }.filter { f ->
            (f.parentFile.name == "panel" && protocolo.none { f.name.startsWith(it) }) ||
                f.name in setOf("UnifiCliente.kt", "CasaHA.kt", "Podcasts.kt")
        }
    }

    /** As frases de um arquivo. No roteador e na Casa, todo texto conta (as frases saem de `when`, sem chamada própria). */
    private fun frases(f: File): List<String> {
        val codigo = f.readLines().filterNot { l -> l.trimStart().let { it.startsWith("//") || it.startsWith("*") || it.startsWith("/*") } || "Log." in l }
            .joinToString("\n") { it.replace(comentarioNoFim, "") }
        val tudo = f.name == "UnifiCliente.kt" || f.name == "CasaHA.kt"
        return (if (tudo) literal else chamada).findAll(codigo).map { it.groupValues[1].replace("\\\"", "\"") }
            .filter { "{%" !in it && (Regex("[à-úÀ-Ú]").containsMatchIn(it) || Regex("[a-zà-ú]{2,} [a-zà-ú]").containsMatchIn(it)) }
            .map { it.replace(interpolacao, "7") }.toList()
    }

    @Test fun asFrasesDaTvTemTraducaoNoPainel() {
        val linhas = File(raiz, "app/src/main/assets/painel/i18n-en.js").readLines()
        val meio = linhas.indexOf("},P:[")
        val exatas = HashSet<String>()
        for (l in linhas.subList(0, meio)) if (l.startsWith("\"")) JSONObject("{${l.removeSuffix(",")}}").keys().forEach {
            exatas.add(it); exatas.add(it.replace(Regex("\\s+"), " ").trim())
        }
        val padroes = linhas.subList(meio + 1, linhas.size).filter { it.startsWith("[") }
            .mapNotNull { l -> runCatching { Regex(JSONArray(l.removeSuffix(",")).getString(0).replace(Regex("^\\^ "), "^")) }.getOrNull() }
        assertTrue("li o arquivo do inglês", exatas.size > 1000 && padroes.size > 100)

        val faltam = ArrayList<String>()
        var lidas = 0
        for (f in arquivos()) for (frase in frases(f)) {
            lidas++
            val t = frase.replace(Regex("\\s+"), " ").trim()
            if (t.isEmpty() || t in internas || t in exatas || t.replaceFirstChar { it.lowercase() } in exatas) continue
            if (padroes.none { it.containsMatchIn(t) }) faltam += "${f.name}: $t"
        }
        assertTrue("li poucas frases: $lidas", lidas > 150)
        assertEquals("frases da TV sem tradução no painel", "", faltam.distinct().joinToString("\n"))
    }
}
