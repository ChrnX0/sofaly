package br.paulo.tvlauncher

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Coerência site x app (04/12/2026, pedido do coordenador): cada "Onde: Configurações › ..." do site (site/features.html e
 * site/<idioma>/features.html) tem de usar os nomes que a TV mostra, NA MESMA LÍNGUA (res/values-<l>). Achados de hoje: "Casa e
 * automações" escrito "House and", "Mostrar como unidade de rede" (a TV diz "Mostrar a TV como..."), "Sistema › Limpeza"
 * (a limpeza mora em Sistema › Avançado), "Configurações › Avançado" sem a porta Sistema, "Áudio e legendas" (a linha não
 * existe: são "Áudio preferido" e "Segundo idioma"), e em 25 das 26 línguas traduções que nunca foram os nomes da TV.
 *
 * Os caminhos são os `<span>` depois do "Onde:" que têm "›"; a mesma posição em todas as línguas ([CAMINHOS]). O que não é
 * tela das Configurações (menu do player, segure VOLTAR, painel web, categorias da HOME) não entra. Falhou? Troque o texto do
 * site pelo nome que a TV mostra (a mensagem traz os dois); se o nome da TV mudou de propósito, mude o site junto.
 */
class SiteCaminhosTest {
    private val raiz = listOf(File("."), File("..")).first { File(it, "site/features.html").isFile }

    /** Posição do `<span>` no site em inglês -> as chaves dos textos da TV, uma por segmento do caminho completo. */
    private val CAMINHOS: Map<Int, List<String>> = mapOf(
        1 to listOf("cfg_titulo", "cfgg_g1", "cfg_extras_secao"),
        2 to listOf("cfg_titulo", "cfgg_g1"),
        4 to listOf("cfg_titulo", "cfgg_g4"),
        5 to listOf("cfg_titulo", "cfgg_g1"),
        6 to listOf("cfg_titulo", "cfgg_g1"),
        7 to listOf("cfg_titulo", "cfgg_g1"),
        9 to listOf("cfg_titulo", "cfgg_g1"),
        11 to listOf("cfg_titulo", "cfgg_g1", "plg_titulo"),
        12 to listOf("cfg_titulo", "cfgg_g2", "idioma_titulo"),
        13 to listOf("cfg_titulo", "cfgg_g2"),
        14 to listOf("cfg_titulo", "cfgg_g2", "sv_titulo"),
        16 to listOf("cfg_titulo", "cfgg_g2", "cf_segundo"),
        26 to listOf("cfg_titulo", "cfgg_g4", "cl_desligar"),
        27 to listOf("cfg_titulo", "cfgg_g5", "aut_titulo"),
        28 to listOf("cfg_titulo", "cfgg_g4", "cfg_extras_secao"),
        29 to listOf("cfg_titulo", "cfgg_g4", "cfg_extras_secao"),
        30 to listOf("cfg_titulo", "cfgg_g5", "aut_titulo"),
        31 to listOf("cfg_titulo", "cfgg_g4", "cl_clima"),
        32 to listOf("cfg_titulo", "cfgg_g4", "ds_secao"),
        33 to listOf("cfg_titulo", "cfgg_g4", "cfg_extras_secao"),
        34 to listOf("cfg_titulo", "cfgg_g4", "cfg_extras_secao"),
        35 to listOf("cfg_titulo", "cfgg_g4", "cl_clima"),
        38 to listOf("cfg_titulo", "cfgg_g3", "cfg_extras_secao"),
        39 to listOf("cfg_titulo", "cfgg_g3", "cfg_extras_secao"),
        40 to listOf("cfg_titulo", "cfgg_g3", "l51_wifi_titulo"),
        41 to listOf("cfg_titulo", "cfgg_g3"),
        42 to listOf("cfg_titulo", "cfgg_g3", "cfg_extras_secao"),
        43 to listOf("cfg_titulo", "cfgg_g3", "cuidar_titulo"),
        44 to listOf("cfg_titulo", "cfgg_g5", "cl_entrar_celular"),
        46 to listOf("cfg_titulo", "cfgg_g5", "ur_titulo"),
        48 to listOf("cfg_titulo", "cfgg_g5", "cl_claude_internet"),
        51 to listOf("cfg_titulo", "cfgg_g6", "bkn_titulo"),
        52 to listOf("cfg_titulo", "cfgg_g6", "bkn_titulo"),
        53 to listOf("cfg_titulo", "cfgg_g6"),
        54 to listOf("cfg_titulo", "cfgg_g6", "extras_titulo", "cfg2_sec_ferramentas", "elv_placar_titulo"),
        55 to listOf("cfg_titulo", "cfgg_g6", "ver_novidades"),
        56 to listOf("cfg_titulo", "cfgg_g6", "extras_titulo", "cfg2_sec_ferramentas", "rel_titulo"),
        57 to listOf("cfg_titulo", "cfgg_g6", "cl_limpeza"),
        58 to listOf("cfg_titulo", "cfgg_g1", "tt_titulo"),
        59 to listOf("cfg_titulo", "cfgg_g1", "rec_aj_simples"),
        60 to listOf("cfg_titulo", "cfgg_g1", "cfg_extras_secao"),
        61 to listOf("cfg_titulo", "cfgg_g1", "cfg_sec_leitura", "elv_ac_titulo"),
        62 to listOf("cfg_titulo", "cfgg_g5", "cl_cf_pin"),
        63 to listOf("cfg_titulo", "cfgg_g6"),
        64 to listOf("cfg_titulo", "cfgg_g6", "extras_titulo", "cfg2_sec_ferramentas"),
        65 to listOf("cfg_titulo", "cfgg_g1", "cfg_extras_secao"),
    )

    /** O site húngaro tem 64 caminhos, não 66 (faltam dois e a ordem difere): posição lá -> posição no inglês. */
    private val HU: Map<Int, Int> = mapOf(0 to 0, 1 to 1, 2 to 2, 4 to 4, 5 to 5, 6 to 6, 7 to 7, 9 to 9, 11 to 12, 12 to 14, 14 to 16, 24 to 26, 25 to 27, 26 to 28, 27 to 29, 28 to 30, 29 to 31, 30 to 32, 31 to 33, 32 to 34, 33 to 35, 36 to 38, 37 to 39, 38 to 40, 39 to 41, 40 to 42, 41 to 43, 42 to 44, 44 to 46, 46 to 48, 49 to 51, 50 to 52, 51 to 53, 52 to 54, 53 to 55, 54 to 56, 55 to 57, 56 to 58, 57 to 60, 59 to 61, 60 to 62, 61 to 63)

    private fun pastas(l: String) = when (l) {
        "pt-PT" -> listOf("values-pt-rPT", "values-pt", "values")
        "zh" -> listOf("values-zh-rCN", "values")
        "id" -> listOf("values-in", "values")
        "pt" -> listOf("values-pt", "values")
        "en" -> listOf("values")
        else -> listOf("values-$l", "values")
    }

    private val cacheTextos = HashMap<String, Map<String, String>>()
    private fun textos(l: String): Map<String, String> = cacheTextos.getOrPut(l) {
        val f = DocumentBuilderFactory.newInstance()
        val saida = HashMap<String, String>()
        for (pasta in pastas(l).reversed()) {
            File(raiz, "app/src/main/res/$pasta").listFiles { a -> a.name.endsWith(".xml") }.orEmpty().forEach { arq ->
                val doc = runCatching { f.newDocumentBuilder().parse(arq) }.getOrNull() ?: return@forEach
                val nos = doc.getElementsByTagName("string")
                for (i in 0 until nos.length) {
                    val no = nos.item(i)
                    var v = no.textContent.replace("\\'", "'").replace("\\\"", "\"").trim()
                    if (v.length > 1 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length - 1)
                    saida[no.attributes.getNamedItem("name").nodeValue] = v
                }
            }
        }
        saida
    }

    /** O nome na língua [l], sem o parêntese final ("(MCP)", "(cartões grandes...)"), que o site não repete. */
    private fun nome(l: String, chave: String): String =
        (textos(l)[chave] ?: error("a TV não tem $chave em ${pastas(l)}")).replace(Regex("""\s*[（(][^（()）]*[)）]\s*$"""), "")

    private fun nrm(x: String) = x.replace('\u2019', '\'').replace('\u2018', '\'').replace('\u02bc', '\'').replace('\u00a0', ' ').lowercase()

    private fun desescapa(t: String) = t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        .replace("&#39;", "'").replace("&nbsp;", " ")

    private fun caminhosDoSite(arq: File): List<String> =
        Regex("""</b> <span>([^<]*›[^<]*)</span>""").findAll(arq.readText()).map { desescapa(it.groupValues[1]).trim() }.toList()

    /** Só o último segmento pode ter palavras depois do nome ("(QR)", "...einschalten", "...でログイン"). */
    private fun nomeIgual(visto: String, certo: String, ultimo: Boolean): Boolean {
        val a = nrm(visto); val b = nrm(certo)
        return a == b || (ultimo && a.startsWith(b) && a.length > b.length && (a[b.length] in " '(\u3000\uff08" || a[b.length].code > 0x2E80))
    }

    /** null = o caminho confere; senão, o que a TV mostra. */
    private fun confere(l: String, i: Int, texto: String): String? {
        val chave = CAMINHOS.getValue(i)
        val certo = chave.map { nome(l, it) }
        val n = certo.size
        val cfg = nome(l, "cfg_titulo")
        val pecas = texto.replace(Regex("""[.。।۔]\s*$"""), "").split('›').map { it.trim() }
        val minStart = if (chave[0] == "cfg_titulo" || chave.take(2) == listOf("cl_aba_sistema", "cfg2_aba_avancado")) 1 else 0
        for (m in n downTo n - minStart) {
            if (pecas.size < m) continue
            val cauda = pecas.takeLast(m); val e = certo.takeLast(m)
            val primeiro = if (m > 1) nrm(cauda[0]).endsWith(nrm(e[0])) else nomeIgual(cauda[0], e[0], true)
            val resto = cauda.drop(1).zip(e.drop(1)).withIndex().all { (j, par) -> nomeIgual(par.first, par.second, j == m - 2) }
            if (!primeiro || !resto) continue
            val antes = if (pecas.size > m) pecas[pecas.size - m - 1] else ""
            if (m < n && (nrm(antes).endsWith(nrm(cfg)) || (nrm(cauda[0]) != nrm(e[0]) && nrm(cauda[0]).endsWith(nrm(cfg) + " " + nrm(e[0]))))) continue
            return null
        }
        return certo.joinToString(" › ")
    }

    @Test fun osCaminhosDoSiteUsamOsNomesDaTv() {
        val en = caminhosDoSite(File(raiz, "site/features.html"))
        assertTrue("o site em inglês deveria ter 66 caminhos (achei ${en.size}): atualize o mapa CAMINHOS", en.size == 66)
        val linguas = listOf("en") + File(raiz, "site").listFiles { d -> File(d, "features.html").isFile }!!.map { it.name }.sorted()
        val erros = ArrayList<String>()
        for (l in linguas) {
            val arq = if (l == "en") File(raiz, "site/features.html") else File(raiz, "site/$l/features.html")
            val vistos = caminhosDoSite(arq)
            if (l == "hu") assertEquals("hu: o site mudou de forma; refaça o mapa HU", 64, vistos.size)
            else assertEquals("$l: o site deveria ter a mesma quantidade de caminhos que o inglês", en.size, vistos.size)
            vistos.forEachIndexed { k, texto ->
                val i = if (l == "hu") HU[k] else k
                if (i == null || i !in CAMINHOS) return@forEachIndexed
                val certo = confere(l, i, texto)
                if (certo != null) erros += "$l #$k: “$texto” — a TV mostra: $certo"
            }
        }
        assertEquals("caminhos do site que não são os nomes da TV (${erros.size}):\n" + erros.joinToString("\n"), 0, erros.size)
    }
}
