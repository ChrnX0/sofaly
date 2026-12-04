package br.paulo.tvlauncher

import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test

/**
 * Scripts do painel rodando de verdade no Node (03/12/2026), sem navegador: o i18n.js com cada língua e o testador de
 * teclas do extras.js. Sem Node na máquina o teste é pulado (como o openssl no CertificadoX509Test); os runners do
 * GitHub já trazem Node. Os roteiros JS ficam em test/resources/panel-node/.
 */
class PanelScriptsNodeTest {
    private val LINGUAS = listOf("en", "es", "fr", "de", "it", "pl", "ru", "tr", "ar", "hi", "id", "ja", "ko", "zh",
        "nl", "sv", "da", "nb", "fi", "cs", "el", "hu", "ro", "uk", "vi", "th")

    private fun pasta(): File = listOf("src/main/assets/painel", "app/src/main/assets/painel").map(::File).first { it.isDirectory }

    private fun node(): String? {
        val doPath = System.getenv("PATH").orEmpty().split(File.pathSeparator).map { File(it, "node") }
        return (doPath + listOf(File("/usr/bin/node"), File("/usr/local/bin/node"), File("/opt/node22/bin/node")))
            .firstOrNull { it.canExecute() }?.path
    }

    private fun roteiro(nome: String): String = File(javaClass.getResource("/panel-node/$nome")!!.toURI()).path

    private fun rodar(vararg args: String): String {
        val n = node()
        Assume.assumeNotNull(n)
        val p = ProcessBuilder(listOf(n!!) + args).redirectErrorStream(false).start()
        val saida = p.inputStream.bufferedReader().readText()
        val erro = p.errorStream.bufferedReader().readText()
        assertEquals("node saiu com erro: $erro", 0, p.waitFor())
        return saida
    }

    private fun traduzir(lingua: String, textos: List<String>): List<String?> {
        val entrada = File.createTempFile("textos", ".json").apply { writeText(JSONArray(textos).toString()); deleteOnExit() }
        val r = JSONArray(rodar(roteiro("translate.js"), pasta().path, lingua, entrada.path))
        return (0 until r.length()).map { if (r.isNull(it)) null else r.getString(it) }
    }

    /**
     * O traduzir() apara o texto antes de procurar; chaves e padrões que começam ou terminam com espaço (pedaços
     * montados com append: " · ligado", "1. Toque em ") nunca casavam e ficavam em português nas 25 línguas.
     */
    @Test fun pedacosComEspacoNaPontaSaoTraduzidos() {
        val textos = listOf(" · ligado", " · desligado", " · entrando…", " · conectado", " · conectado como maria@x",
            "1. Toque em ", " Top 250 · Trakt · 250 títulos · x")
        for (l in LINGUAS) {
            val r = traduzir(l, textos)
            for (i in textos.indices) assertNotNull("i18n-$l.js: \"${textos[i]}\" ficou em português", r[i])
        }
        assertEquals(listOf("· on", "· off", "· signing in…", "· connected", "· connected as maria@x", "1. Tap",
            "Top 250 · Trakt · 250 titles · x"), traduzir("en", textos))
    }

    /** Frases da página de Apps montadas com o nome do app ou uma contagem (desinstalar, esconder, lote...). */
    @Test fun frasesDaPaginaDeAppsSaoTraduzidas() {
        val textos = listOf("Desinstalar Netflix?", "Esconder Netflix?", "Mostrar Netflix?", "Abrir Netflix?", "Parar Netflix?",
            "Netflix desinstalado.", "3 selecionado(s)", "Desinstalar 3 app(s)?", "Esconder 2 app(s): Netflix, YouTube.",
            "Netflix aberto na TV.", "Netflix 1.2.3 instalado.", "Shizuku vai rodar como o launcher e ler os dados dele.",
            "Esconder: 2 de 3 feito(s).", "Parar: 1 de 3 feito(s). Falhou: X: erro", "Desinstalar: 2 feito(s) antes de cancelar.")
        for (l in LINGUAS) {
            val r = traduzir(l, textos)
            // null = nenhuma entrada casou (ficou em português). Igual ao original pode ser certo: "desinstalado" em espanhol.
            for (i in textos.indices) assertNotNull("i18n-$l.js: \"${textos[i]}\" ficou em português", r[i])
        }
        assertEquals(listOf("Uninstall Netflix?", "Hide Netflix?", "Show Netflix?", "Open Netflix?", "Stop Netflix?",
            "Netflix uninstalled.", "3 selected", "Uninstall 3 app(s)?", "Hide 2 app(s): Netflix, YouTube.",
            "Netflix opened on the TV.", "Netflix 1.2.3 installed.", "Shizuku will run as the launcher and read its data.",
            "Hide: 2 of 3 done.", "Stop: 1 of 3 done. Failed: X: erro", "Uninstall: 2 done before canceling."), traduzir("en", textos))
    }

    private fun linhaChave(estado: JSONObject, chave: String): JSONObject {
        val arq = File.createTempFile("estado", ".json").apply { writeText(estado.toString()); deleteOnExit() }
        return JSONObject(rodar(roteiro("switch-row.js"), File(pasta(), "extras.js").path, arq.path, chave))
    }

    private fun dicas(o: JSONObject) = o.getJSONArray("dicas").let { a -> (0 until a.length()).map { a.getString(it) } }

    /**
     * Janela de atualização e diário de DNS só agem com o Device Owner (ExtrasDO.aplicar volta cedo sem ele; caça
     * 03/12/2026): sem dono, a chave no painel diz isso embaixo do nome, em vez de parecer ligada e funcionando.
     */
    @Test fun chaveSoComDonoAvisaQuandoNaoEDono() {
        val semDono = JSONObject().put("chaves", JSONObject().put("JANELA_OTA", true).put("DIARIO_DNS", false).put("MODO_LEVE", true))
            .put("comPin", JSONArray()).put("dono", false).put("soComDono", JSONArray(listOf("JANELA_OTA", "DIARIO_DNS")))
        val aviso = "Só funciona com o launcher como dono da TV (Device Owner)"
        assertEquals(listOf(aviso), dicas(linhaChave(semDono, "JANELA_OTA")))
        assertEquals(listOf(aviso), dicas(linhaChave(semDono, "DIARIO_DNS")))
        assertEquals(emptyList<String>(), dicas(linhaChave(semDono, "MODO_LEVE")))
        assertEquals(emptyList<String>(), dicas(linhaChave(JSONObject(semDono.toString()).put("dono", true), "JANELA_OTA")))
        // O nome continua o mesmo (a estrela de "Seus atalhos" e o Desfazer usam o rótulo).
        assertEquals("Atualização do sistema só de madrugada (3h às 5h)", linhaChave(semDono, "JANELA_OTA").getString("nome"))
        for (l in LINGUAS) assertNotNull("i18n-$l.js: \"$aviso\" ficou em português", traduzir(l, listOf(aviso))[0])
    }

    private fun testador(cenario: String): JSONObject =
        JSONObject(rodar(roteiro("key-tester.js"), File(pasta(), "extras.js").path, cenario))

    private fun porVolta(o: JSONObject) = o.getJSONArray("leiturasPorVolta").let { a -> (0 until a.length()).map { a.getInt(it) } }

    /** Dois cliques em "Testar teclas" = uma volta só (antes eram duas, 2 pedidos por segundo à TV). */
    @Test fun testadorDeTeclasNaoDobraAVolta() {
        val o = testador("dois-cliques")
        assertEquals(listOf(1, 1, 1), porVolta(o))
        assertEquals(1, o.getInt("pendentes"))
    }

    /** Uma leitura que falha mostra o erro e a volta continua (antes morria calada, presa em "Armado"). */
    @Test fun testadorDeTeclasSobreviveALeituraQueFalha() {
        val o = testador("leitura-falha")
        assertEquals(listOf(1, 1, 1), porVolta(o))
        assertTrue(o.toString(), o.getJSONArray("saidas").toString().contains("pedido demorou demais"))
        assertEquals("OK (23) selecionar · controle", o.getString("saidaFinal"))
    }

    /** Item 400 (Sala, 03/12): o testador armado escrevia por cima do diário de DNS a cada 1 s (os dois usavam #saidaExtras). */
    @Test fun testadorDeTeclasNaoApagaODiarioDeDns() {
        val o = testador("diario-durante")
        assertEquals("    3  exemplo.com  (Navegador)", o.getString("saidaDiario"))
        assertEquals("OK (23) selecionar · controle", o.getString("saidaFinal"))
    }

    // ---------- roteiro da Sala (03/12/2026): funções do app.js rodando no Node, panel-node/panel-fixes.js ----------

    private fun cenario(nome: String): JSONObject = JSONObject(rodar(roteiro("panel-fixes.js"), pasta().path, nome))

    /**
     * Item 379: abrir Sistema duas vezes rápido dobrava as cópias automáticas (as duas cargas limpavam a lista antes de
     * esperar a TV e as duas acrescentavam depois). O mesmo jeito em fotos, vídeos, acessos e contas de TV. Agora a lista
     * é montada e trocada de uma vez, e a resposta velha (que chega depois da nova) é ignorada.
     */
    @Test fun cargasCruzadasNaoDobramAsListas() {
        for (carga in listOf("carregarCopias", "carregarFotos", "carregarVideos", "carregarRegistro", "carregarTv")) {
            val o = cenario("corrida-$carga")
            assertEquals("$carga: linhas depois da resposta nova", o.getInt("esperado"), o.getInt("depoisDaNova"))
            assertEquals("$carga: a resposta velha somou ou trocou as linhas", o.getInt("esperado"), o.getInt("final"))
        }
    }

    /** Itens 343 e 377: o QR em data: era bloqueado pela CSP (img-src 'self' blob:); vai por blob: e o anterior é solto. */
    @Test fun qrDoConviteVaiPorBlob() {
        val o = cenario("qr-convite")
        assertTrue(o.toString(), o.getString("primeiro").startsWith("blob:"))
        assertTrue(o.toString(), o.getString("segundo").startsWith("blob:"))
        assertEquals("image/png", o.getString("tipo"))
        assertEquals("os bytes do PNG", o.getString("png"), o.getString("bytes"))
        assertEquals("o QR anterior não foi solto", o.getString("primeiro"), o.getJSONArray("soltos").getString(0))
    }

    @Test fun qrDaChaveDeRecuperacaoVaiPorBlobESomeAoFechar() {
        val o = cenario("qr-recuperacao")
        assertTrue(o.toString(), o.getString("src").startsWith("blob:"))
        assertEquals("", o.getString("depoisDeFechar"))
        assertEquals(o.getString("src"), o.getJSONArray("soltos").getString(0))
    }

    /**
     * Item 279: ir para um cartão de outra página rolava uma vez só; os carregadores da página enchiam cartões acima
     * depois e o alvo acabava 360 a 2200 px abaixo. Agora a página acompanha o cartão enquanto ela se arma (até 3 s)
     * e o realce dura até ela parar.
     */
    @Test fun irParaSegueOCartaoEnquantoAPaginaSeArma() {
        val o = cenario("irpara-assenta")
        assertEquals("sistema", o.getJSONArray("abas").getString(0))
        assertEquals(0, o.getInt("topoNoInicio"))
        assertEquals("o cartão saiu da vista quando a página cresceu acima dele", 0, o.getInt("topoFinal"))
        assertTrue(o.getBoolean("realceNoMeio"))
        assertTrue(!o.getBoolean("realceNoFim"))
        assertEquals(0, o.getInt("pendentes"))
    }

    /** A pessoa rolou (roda, toque, tecla): o painel para de puxar a página e solta os ouvintes. */
    @Test fun irParaParaQuandoAPessoaRola() {
        val o = cenario("irpara-usuario-rola")
        assertEquals(500, o.getInt("topoFinal"))
        assertEquals(0, o.getInt("ouvintesSobrando"))
    }

    /**
     * Itens 300 e 342: recado escrito num status de outra página não aparece (a outra página está escondida). O cartão do
     * clima escrevia em #statusControle; o PIN do painel e o das crianças, em #statusConfig (Tela inicial). O roteiro lê o
     * index.html e cada ouvinte dos scripts (e um nível de função chamada, menos os carregar*) e lista os que erram.
     */
    @Test fun recadoApareceNaPaginaDeQuemPediu() {
        val r = JSONArray(rodar(roteiro("status-places.js"), pasta().path))
        val lista = (0 until r.length()).map { r.getJSONObject(it) }.joinToString("\n") {
            "${it.getString("arquivo")}:${it.getInt("linha")} #${it.getString("controle")} (${it.getString("pagina")}) escreve em " +
                "#${it.getString("status")} (${it.getString("paginaStatus")})" + (it.optString("via").takeIf(String::isNotEmpty)?.let { v -> " via $v()" } ?: "")
        }
        assertTrue("recado em outra página:\n$lista", r.length() == 0)
    }

    /** gravarConfig é chamado por opções de várias páginas: o erro não pode ir só para #statusConfig escondido. */
    @Test fun erroDeGravarConfigApareceForaDaTelaInicial() {
        val o = cenario("gravar-config-outra-pagina")
        val avisos = o.getJSONArray("avisos")
        assertEquals(o.toString(), 1, avisos.length())
        assertEquals("valor inválido", avisos.getJSONArray(0).getString(0))
        assertEquals("erro", avisos.getJSONArray(0).getString(1))
    }

    /**
     * Caça 03/12/2026: o convite de um dia é "usar o controle e abrir apps", sem ver a tela. A página Controle pedia a
     * foto a cada 2 s mesmo assim, a TV recusava sempre e o lugar da tela mostrava o erro. Para a visita não pede nada
     * (o style.css esconde a área); família e dono continuam com a foto.
     */
    @Test fun visitaNaoPedeAFotoDaTela() {
        val visita = cenario("foto-convidado")
        assertEquals(visita.toString(), 0, visita.getInt("pedidos"))
        assertEquals("a visita não fica pedindo de novo", 0, visita.getInt("pendentes"))
        for (papel in listOf("familia", "dono")) assertTrue("$papel vê a tela", cenario("foto-$papel").getInt("pedidos") >= 1)
    }

    /**
     * Caça 03/12/2026: a TV guarda o diário de DNS de 7 dias e o servidor aceita ?dia=, mas o painel só pedia o de hoje.
     * Agora o seletor ao lado do botão lista os dias guardados (o de agora marcado) e pede o dia escolhido.
     */
    @Test fun diarioDeDnsMostraOutrosDias() {
        val o = cenario("diario-dias")
        assertEquals(listOf("2026-12-03", "2026-12-02", "2026-11-30"), o.getJSONArray("opcoes").let { a -> (0 until a.length()).map(a::getString) })
        val hoje = o.getJSONObject("depoisDeHoje")
        assertEquals("2026-12-03", hoje.getString("valor"))
        assertTrue("o seletor aparece depois da primeira leitura", hoje.getBoolean("visivel"))
        assertEquals("    3  hoje.com  (Navegador)", hoje.getString("saida"))
        assertEquals("    7  ontem.com  (Jogo)", o.getString("ontem"))
        assertEquals("Nada registrado neste dia.", o.getString("vazio"))
        val pedidos = o.getJSONArray("pedidos").let { a -> (0 until a.length()).map(a::getString) }
        assertTrue(pedidos.toString(), "/api/extras/diario?dia=2026-12-02" in pedidos && "/api/extras/diario?dia=2026-11-30" in pedidos)
        assertEquals("o PIN é pedido uma vez (o botão); trocar o dia vai direto enquanto a sessão está confirmada", 1, o.getInt("pins"))
        assertEquals("2026-11-30", o.getString("valorFinal"))
        assertTrue("o dia aparece por extenso", o.getString("rotulo").isNotBlank() && o.getString("rotulo") != "2026-12-03")
    }

    /**
     * Caça 03/12/2026: as receitas prontas ("Para quem é esta TV?") tinham as rotas no servidor e nada no painel. O cartão
     * lista as 4, o que cada uma muda e os avisos; aplicar e desfazer passam pelo quadro de confirmação, e a recusa de PIN
     * da TV ("faça na TV") vira recado no quadro, em vez do campo de PIN que a rota nunca aceita.
     */
    @Test fun receitasProntasNoPainel() {
        val o = cenario("receitas")
        val antes = o.getJSONArray("antes")
        assertEquals(4, antes.length())
        fun textos(i: Int) = antes.getJSONObject(i).getJSONArray("textos").toString()
        assertTrue(textos(0), "TV da vó" in textos(0) && "Tela fácil: ligado" in textos(0) && "A Tela fácil só fecha com o PIN" in textos(0))
        assertTrue(textos(1), "Ainda não há PIN" in textos(1) && "plano pago" in textos(1))
        assertTrue(textos(2), "Esta TV já está assim." in textos(2))
        assertTrue("nada a mudar: Aplicar desligado", antes.getJSONObject(2).getBoolean("desativado"))
        assertTrue(textos(3), "Pede o PIN: faça na TV." in textos(3))
        assertTrue("pede o PIN: Aplicar desligado", antes.getJSONObject(3).getBoolean("desativado"))
        assertTrue("sem nada para desfazer, Desfazer fica escondido", o.getBoolean("desfazerAntes"))
        val chamadas = o.getJSONArray("chamadas").let { a -> (0 until a.length()).map { a.getJSONArray(it) } }
            .map { listOf(it.getString(0), it.getString(1), it.optJSONObject(2)?.optString("receita")) }
        assertTrue(chamadas.toString(), listOf("POST", "receitas/aplicar", "VO") in chamadas)
        assertTrue(chamadas.toString(), listOf("POST", "receitas/desfazer", null) in chamadas)
        val depois = o.getJSONObject("depois")
        assertTrue("a receita aplicada fica marcada", depois.getJSONArray("textos").getJSONArray(0).toString().contains("Em uso"))
        assertTrue("depois de aplicar, Desfazer aparece", !depois.getBoolean("desfazerOculto"))
        assertEquals("Sua TV está pronta. Desfazer deixa tudo como estava.", depois.getString("status"))
        assertEquals("Tudo voltou a ser como era.", o.getString("desfeito"))
        val ultima = o.getJSONArray("confirmacoes").let { it.getJSONObject(it.length() - 1) }
        assertEquals("faça na TV: pede o PIN", ultima.getString("erro"))
        assertTrue("a recusa da TV não pode virar o campo de PIN do quadro", !ultima.getBoolean("pin"))
    }
}
