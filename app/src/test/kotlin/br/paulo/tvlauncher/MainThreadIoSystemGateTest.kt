package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caça de 03/12/2026 (disco, rede e travas na thread da tela, :system e :core): prende cada chamada corrigida no lugar.
 * Cada caso diz o que travava (com dois revisores confirmando) e o que a correção mantém. Lê o código-fonte, como os
 * outros portões (HttpGateTest): quem desfizer a correção vê aqui o porquê antes de ver o ANR na TV.
 */
class MainThreadIoSystemGateTest {
    private fun fonte(nome: String) = CodeSource.file(nome).readText()

    /** O texto de [inicio] até [fim] (exclusivo), ou até o fim do arquivo. */
    private fun trecho(nome: String, inicio: String, fim: String? = null): String {
        val f = fonte(nome)
        val a = f.indexOf(inicio).also { assertTrue("$nome: não achei \"$inicio\"", it >= 0) }
        val b = fim?.let { f.indexOf(it, a + inicio.length) }?.takeIf { it > a } ?: f.length
        return f.substring(a, b)
    }

    /** Em [texto], [depois] só aparece depois de [antes] (ou seja, dentro do bloco de fundo que [antes] abre). */
    private fun soDepois(onde: String, texto: String, antes: String, depois: String) {
        val a = texto.indexOf(antes); val d = texto.indexOf(depois)
        assertTrue("$onde: falta \"$antes\"", a >= 0)
        assertTrue("$onde: falta \"$depois\"", d >= 0)
        assertTrue("$onde: \"$depois\" voltou para antes de \"$antes\" (thread da tela)", d > a)
    }

    @Test fun relaySemTravaDoObjetoNaRede() {
        val f = fonte("RelayTv.kt")
        // A trava do objeto é a que MainActivity.onCreate, BootReceiver e "remover casa" pegam na thread da tela.
        assertFalse("receber() não pode voltar a ser @Synchronized (rede de até 46 s presa na trava do objeto)",
            Regex("""@Synchronized\s+fun receber""").containsMatchIn(f))
        assertTrue(f.contains("synchronized(caixa) { receberJa("))
        val processar = trecho("RelayTv.kt", "private fun processar(", "/** Pedido do painel")
        assertTrue("processar() trata (tecla de fora: fila do adb, LG) na trava da caixa, não na do objeto", processar.contains("synchronized(caixa)"))
        assertFalse(processar.contains("synchronized(this)"))
        assertTrue("a identidade já guardada volta sem a trava (o player chama da thread da tela)",
            f.contains("fun identidade(ctx: Context): Identidade? = cache ?: synchronized(this)"))
    }

    @Test fun fotosDaRedeGravamNaFila() {
        val t = trecho("FotosRede.kt", "fun escolher(", "fun talvezSincronizar(")
        soDepois("FotosRede.escolher", t, "fila.execute", "gravarAtomico")
        soDepois("FotosRede.escolher", t, "fila.execute", "arquivoOrigem(app).delete()")
    }

    @Test fun preferenciasDoCliqueSemCommit() {
        assertTrue(trecho("BetweenTvs.kt", "fun save(", "\n").contains(".apply()"))
        assertTrue("religar o painel pelas Configurações (thread da tela) não faz commit",
            trecho("PainelArmazem.kt", "fun definirDesligadoPorErros(", "fun podeLigar(").contains("if (sim) ed.commit() else ed.apply()"))
        assertFalse(fonte("LocalProfileStore.kt").contains(".commit()"))
        val definir = trecho("Perfil.kt", "fun definirAtiva(", "fun limparAtiva(")
        assertFalse(definir.contains(".commit()"))
        assertFalse(trecho("Perfil.kt", "fun limparAtiva(", "// ----").contains(".commit()"))
    }

    @Test fun perfilDosDadosGravaForaDaTela() {
        val t = trecho("Perfil.kt", "fun sincronizarDados(", "/** \"fulano@gmail.com\"")
        assertTrue(t.contains("PerfilDados.indoGravar(app, chave)"))
        soDepois("Perfil.sincronizarDados", t, "filaDados.execute", "gravarDados(app, chave)")
        assertFalse("o arquivo é escrito só em gravarDados, na fila", trecho("Perfil.kt", "fun sincronizarDados(", "private fun gravarDados(").contains("writeText"))
    }

    @Test fun focoNaoAbreOArquivoDoPerfilACadaTecla() {
        assertTrue(trecho("Estilo.kt", "fun focoAtual(", "\n\n").contains("FocusStyle.lerNoFoco(ctx)"))
        assertTrue(trecho("FocusStyle.kt", "fun lerNoFoco(", "\n").contains("chaveAtivaRecente"))
    }

    @Test fun unidadeDeRedeLigaNaFila() {
        assertTrue(trecho("MtpNaRede.kt", "fun ligar(", "@Synchronized private fun ligarJa(").contains("naFila {"))
        soDepois("MtpNaRede.esquecerTodos", trecho("MtpNaRede.kt", "fun esquecerTodos(", "fun ligar("), "naFila {", "ligarJa(app)")
    }

    @Test fun barramentoDaSofyNaoGravaNaThreadDaTela() {
        val t = trecho("SofyBusTv.kt", "fun emit(", "private fun escoar(")
        assertTrue(t.contains("if (!agora && android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) fila.rodar { escoar(app) }"))
        // O tratador de quedas grava antes de o processo morrer.
        assertTrue(trecho("VigiaAtualizacao.kt", "fun aoCair(", "/** As classes").contains("agora = true"))
    }

    @Test fun midiaRecenteLePerfilNoFundo() {
        soDepois("MidiaRecente.anotar", trecho("MidiaRecente.kt", "fun anotar(", "/** Cópia nossa"), "Fundo.rodar(\"midia-recente\")", "Perfil.chaveDados(app)")
    }

    @Test fun abaAvancadoLeALimpezaNoFundo() {
        val aba = trecho("ConfigAdvancedTab.kt", "fun ConfigLauncherActivity.abaAvancado(", "fun ConfigLauncherActivity.ligarRecurso(")
        for (lento in listOf("Debloat.disponiveis(", "DebloatCatalog.sugestoes(", "DebloatCatalog.catalogo(", "LimpezaMedida.antes(this)", "LimpezaMedida.ultimaFrase("))
            assertFalse("abaAvancado: $lento voltou para a thread da tela", aba.contains(lento))
        soDepois("abaAvancado", aba, "Fundo.rodar(\"limpeza-aba\")", "dadosDaLimpeza(app)")
    }

    @Test fun errosLidosForaDaTela() {
        for (acao in listOf("ERROS -> {", "TESTE_ERRO -> {")) {
            val t = trecho("ControleShizukuReceiver.kt", acao, "// Só pelo adb (05/11/2026): sem extra")
            assertTrue("$acao: goAsync + Fundo", t.contains("goAsync()") && t.contains("Fundo.rodar("))
        }
        soDepois("RelatarProblemaActivity", fonte("RelatarProblemaActivity.kt"), "Fundo.rodar(\"relatar-dados\")", "RelatarProblema.dados(")
        val erros = trecho("DiagnosticoActivity.kt", "private fun mostrarErrosDoLauncher(", "/** Mostra um texto longo")
        assertFalse(erros.contains("RegistroErros.listar("))
        assertFalse(erros.contains("VitaisTv.item("))
        soDepois("DiagnosticoActivity apagar", erros, "Fundo.rodar(\"Diagnostico\")", "RegistroErros.apagarTodos(")
    }

    @Test fun telasLeemArquivosNoFundo() {
        soDepois("PlacarActivity", trecho("PlacarActivity.kt", "override fun onCreate(", "private fun nome("), "Fundo.rodar(\"placar-ler\")", "MedidasTv.linhas(")
        soDepois("JogosActivity", trecho("JogosActivity.kt", "override fun onCreate(", "override fun onResume("), "Fundo.rodar(\"jogos-guardados\")", "RetroLibraryTv.guardada(")
        soDepois("VigiaAtualizacao.aoIniciar", trecho("VigiaAtualizacao.kt", "fun aoIniciar(", "private fun saidas("), "Fundo.rodar(\"vigia-iniciar\")", "mexer(ctx)")
    }

    @Test fun telasDoPlayerNaoRelemPreferenciasNaThreadDaTela() {
        val t = trecho("CrossProcessPrefs.kt", "fun refresh(", "@androidx.annotation.VisibleForTesting")
        assertTrue(t.contains("refrescar()"))
        assertFalse("refresh() que joga fora a cópia faz cada tela do :player reler o dono na thread da tela", t.contains("invalidate()"))
    }
}
