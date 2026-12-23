package br.paulo.tvlauncher

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Confere a estrutura do index.html do painel. Motivo (05/11/2026): um merge local perdeu o </section> da aba Falar, e
 * o navegador pôs as sete abas seguintes DENTRO dela. Com a Falar escondida, todas apareciam vazias, sem nenhum erro.
 * Cada PR que mexe no painel junta abas no mesmo arquivo, então isso pode se repetir em qualquer merge.
 */
class PainelHtmlTest {
    // Os testes de unidade rodam com a pasta do módulo (app/) como diretório atual.
    private val html: String = listOf("src/main/assets/painel/index.html", "app/src/main/assets/painel/index.html")
        .map(::File).first { it.isFile }.readText()

    /** (id, profundidade) de cada <section>, contando só as <section> abertas e fechadas. */
    private fun secoes(): List<Pair<String?, Int>> {
        val r = ArrayList<Pair<String?, Int>>()
        var nivel = 0
        for (m in Regex("""<(/?)section\b([^>]*)>""", RegexOption.IGNORE_CASE).findAll(html)) {
            if (m.groupValues[1] == "/") { nivel--; continue }
            val id = Regex("""\bid="([^"]+)"""").find(m.groupValues[2])?.groupValues?.get(1)
            r.add(id to nivel)
            nivel++
        }
        assertEquals("cada <section> precisa do seu </section>", 0, nivel)
        return r
    }

    /** Ideia 76: a tradução carrega ANTES dos outros scripts (o observador precisa existir quando eles escrevem). */
    @Test fun traducaoCarregaPrimeiro() {
        val i18n = html.indexOf("<script src=\"i18n.js\"")
        assertTrue("index.html carrega i18n.js", i18n >= 0)
        val outros = Regex("""<script\b[^>]*?\bsrc="([^"]+)"""").findAll(html).map { it.groupValues[1] }.toList()
        // Só o compat.js vem antes: ele completa o que falta em navegador velho e o i18n.js já conta com isso.
        assertEquals("compat.js e depois i18n.js", listOf("compat.js", "i18n.js"), outros.take(2))
        val js = listOf("src/main/assets/painel/i18n.js", "app/src/main/assets/painel/i18n.js").map(::File).first { it.isFile }.readText()
        assertTrue("só traduz fora do português", js.contains("/^pt/i.test(idioma)"))
    }

    /**
     * 04/12/2026 (desempenho): os scripts do painel são "defer" para a página desenhar sem esperar por eles. Um script
     * sem defer depois de um com defer rodaria ANTES dele e quebraria a ordem (o app.js precisa vir depois do
     * i18n-<língua>.js, que o i18n.js enfileira com defer). Só compat.js (navegador velho), i18n.js e cadeado.js (redireciona para https) ficam
     * síncronos, no começo.
     */
    @Test fun scriptsDoPainelSaoDeferNaOrdem() {
        val tags = Regex("""<script\b([^>]*)>""").findAll(html).map { it.groupValues[1] }.filter { "src=" in it }.toList()
        assertTrue("o painel tem scripts", tags.size > 20)
        val primeiroDefer = tags.indexOfFirst { "defer" in it }
        assertTrue("nenhum script com defer", primeiroDefer > 0)
        for ((i, t) in tags.withIndex()) {
            if (i >= primeiroDefer) assertTrue("script sem defer depois de um com defer: $t", "defer" in t)
        }
        val sincronos = tags.take(primeiroDefer).map { Regex("""src="([^"]+)"""").find(it)!!.groupValues[1] }
        assertEquals(listOf("compat.js", "i18n.js", "cadeado.js"), sincronos)
        val i18n = listOf("src/main/assets/painel/i18n.js", "app/src/main/assets/painel/i18n.js").map(::File).first { it.isFile }.readText()
        assertTrue("o i18n.js tem de enfileirar a língua com defer", i18n.contains("document.write('<script defer src=\"i18n-'"))
    }

    @Test fun nenhumaAbaDentroDeOutra() {
        val abas = secoes().filter { it.first?.startsWith("aba") == true }
        assertTrue("o painel tem abas", abas.isNotEmpty())
        val nivel = abas.first().second
        for ((id, n) in abas) assertEquals("a aba $id está dentro de outra seção (faltou um </section> antes dela?)", nivel, n)
    }

    @Test fun cadaBotaoDeAbaTemSuaSecao() {
        val ids = secoes().mapNotNull { it.first }.toSet()
        val botoes = Regex("""data-aba="([a-z]+)"""").findAll(html).map { it.groupValues[1] }.toList()
        assertTrue(botoes.isNotEmpty())
        // Convenção do app.js: data-aba="arquivos" mostra a <section id="abaArquivos">; "registro" é a de Acessos.
        for (b in botoes) assertTrue("o botão de aba \"$b\" não tem <section id=\"aba${b.replaceFirstChar { it.uppercase() }}\">",
            "aba" + b.replaceFirstChar { it.uppercase() } in ids)
    }

    /**
     * O servidor só entrega os arquivos da lista TIPOS do PainelWeb.kt. Um <script src> novo que não esteja lá
     * chega como 404 na TV e a aba fica morta, sem erro nenhum no build (10/11/2026: ui.js e ia.js).
     */
    @Test fun todoArquivoDoIndexEstaNaListaDoServidor() {
        val web = CodeSource.file("PainelWeb.kt").readText()
        val usados = Regex("""<(?:script[^>]+src|link[^>]+href)="([^":]+)"""").findAll(html).map { it.groupValues[1] }.toList()
        assertTrue(usados.isNotEmpty())
        for (u in usados) assertTrue("\"$u\" está no index.html mas não na lista TIPOS do PainelWeb.kt", "\"/$u\" to" in web)
    }

    // A CSP do painel tem style-src 'self' sem 'unsafe-inline': um style="..." no HTML é ignorado calado (auditoria
    // 10/11/2026: as quebras de linha do passo do Claude sumiam). Estilo vai no style.css, por classe.
    @Test fun semEstiloInline() {
        assertTrue("index.html tem style=\"...\" (a CSP ignora; use uma classe)", !html.contains(" style=\""))
    }

    /**
     * Todos os scripts são "defer": o /api/estado podia responder antes de sofy-page.js e ui.js rodarem, e o 1º evento
     * "aba" passava batido (aba Sofy presa em "Lendo…", porta Na TV sem contagem). A aba só abre depois de todos.
     */
    @Test fun aAbaSoAbreDepoisDeTodosOsScripts() {
        val js = listOf("src/main/assets/painel/app.js", "app/src/main/assets/painel/app.js").map(::File).first { it.isFile }.readText()
        assertTrue(js.contains("const scriptsProntos = new Promise"))
        val corpo = js.substringAfter("async function abrirPainel() {").substringBefore("mudarAba(")
        assertTrue(corpo.contains("await scriptsProntos"))
    }
}
