package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caça de disco/IPC na thread da tela (03/12/2026). Cada ponto corrigido fica preso aqui pelo que o código precisa ter
 * (a fila, o Fundo, o goAsync) e pelo que não pode voltar (a chamada que travava a tela). Mexeu de propósito num desses
 * pontos? Mantenha o trabalho fora da thread da tela e ajuste a linha daqui junto.
 */
class MainThreadIoGateTest {
    private class Ponto(val arquivo: String, val porque: String, val tem: List<String> = emptyList(), val naoTem: List<Regex> = emptyList())

    private val pontos = listOf(
        Ponto("Fundo.kt", "a fila serial usada pelas escritas em ordem", tem = listOf("class Fila(", "limitedParallelism(1")),
        Ponto("Gravacoes.kt", "o estado da gravação e o fechar do canal (dreno do HTTP) saem da tela",
            tem = listOf("Fundo.Fila(\"gravacao-estado\")", "Fundo.rodar(\"gravacao-parar\")")),
        Ponto("GravacaoServico.kt", "o receptor arma as gravações no fundo", tem = listOf("goAsync()", "\"gravacoes-armar\"", "\"gravacao-agendada\"")),
        Ponto("BootReceiver.kt", "armar as gravações ao ligar a TV no fundo", tem = listOf("\"gravacoes-armar\"")),
        // Binders logo depois do 1º quadro no boot (reboot da v496019, 11/12/2026): alarmes, servidores e vigias no fundo.
        Ponto("BootReceiver.kt", "alarmes e servidores do boot no fundo", tem = listOf("Fundo.rodar(\"boot-resto\") { ligarNoFundo(app) }")),
        Ponto("HomeStartupWork.kt", "painel, relay e vigias da HOME no fundo", tem = listOf("Fundo.rodar(\"home-servicos\")")),
        Ponto("AutorizaShizukuService.kt", "servidores e vigias do serviço de teclas no fundo", tem = listOf("Fundo.rodar(\"a11y-servicos\")")),
        Ponto("AutoDesligar.kt", "os avisos de tela e de som são pedidos no fundo",
            tem = listOf("Fundo.rodar(\"auto-desligar-iniciar\")"), naoTem = listOf(Regex("""fun iniciar\(ctx: Context\) = principal\.post"""))),
        Ponto("RelayTv.kt", "a identidade em cache volta sem trava, e a caixa postal (rede) tem trava própria", tem = listOf("cache ?: synchronized(this)", "synchronized(caixa)")),
        Ponto("ContinuarOutraTv.kt", "identidade, casas e envio no fundo", tem = listOf("Fundo.rodar(\"continuar-enviar\")")),
        Ponto("CasasActivity.kt", "remover a casa no fundo", tem = listOf("Fundo.rodar(\"casas-remover\")")),
        Ponto("GlassBackground.kt", "o fundo de vidro é decodificado antes da tela pedir", tem = listOf("fun aquecer(", "\"fundo-aquecer\"")),
        Ponto("LauncherApp.kt", "cada tela que começa aquece o fundo de vidro", tem = listOf("GlassBackground.aquecer(")),
        Ponto("SomAlarme.kt", "o som do alarme prepara sem esperar o mediaserver", tem = listOf("prepareAsync()"),
            naoTem = listOf(Regex("""\.prepare\(\)\s*$""", RegexOption.MULTILINE))),
        Ponto("AlarmeTocandoActivity.kt", "tocar o alarme sem prepare síncrono", tem = listOf("criarSemEsperar(")),
        Ponto("AlarmesEditor.kt", "ouvir o som do alarme sem prepare síncrono", tem = listOf("criarSemEsperar(")),
        Ponto("SofyBusTv.kt", "o evento vai para a fila; o disco fica fora da tela", tem = listOf("Fundo.Fila(\"sofy-bus\")", "fun escoar(")),
        Ponto("VigiaAtualizacao.kt", "a queda grava na hora (o processo morre já)", tem = listOf("agora = true")),
        Ponto("BrowserActivity.kt", "modo infantil, chave dos dados e relatório fora da tela",
            tem = listOf("lerModoInfantilDoDisco()", "Fundo.Fila(\"navegador-relatorio\")", "chaveDadosLida")),
        Ponto("BloqueioCanaisActivity.kt", "as regras são gravadas na fila", tem = listOf("Fundo.Fila(\"bloqueio-gravar\")")),
        Ponto("AddonsActivity.kt", "as posições são relidas no fundo", tem = listOf("fun recarregarPosicoes(")),
        Ponto("LiveTvListActivity.kt", "o modo infantil é lido no fundo", tem = listOf("Fundo.rodar(\"live-parental\")")),
        Ponto("FilmesPosterMenu.kt", "a capa da HOME é lida no fundo", tem = listOf("Fundo.rodar(\"filmes-menu\")")),
        Ponto("CuidarDeLongeTv.kt", "prefs com apply", naoTem = listOf(Regex("""\.commit\(\)"""))),
        Ponto("FamiliaConectada.kt", "prefs com apply", naoTem = listOf(Regex("""\.commit\(\)"""))),
        Ponto("ModoHospede.kt", "prefs com apply; desligar com PIN no fundo", tem = listOf("Fundo.rodar(\"hospede-desligar\")"),
            naoTem = listOf(Regex("""\.commit\(\)"""))),
        Ponto("DiagnosticoActivity.kt", "os erros do launcher são lidos e apagados no executor",
            tem = listOf("Fundo.rodar(\"Diagnostico\") { RegistroErros.apagarTodos(app)")),
        Ponto("MidiaRedeActivity.kt", "as contas (cifradas) são lidas no fundo", tem = listOf("leituraContas.execute", "private val leituraContas = Executors.newSingleThreadExecutor()")),
        Ponto("OuvirEstado.kt", "o estado do som é gravado na fila, em ordem com o aviso", tem = listOf("Fundo.Fila(\"ouvir-estado\")")),
        Ponto("AutoDesligar.kt", "o estado do som é lido no fundo", tem = listOf("Fundo.rodar(\"auto-desligar-som\")")),
        Ponto("ReceitasActivity.kt", "aplicar e desfazer no fundo", tem = listOf("\"receitas-aplicar\"", "\"receitas-desfazer\"")),
        Ponto("PerfilCriancaTv.kt", "trocar de perfil e marcar criança no fundo", tem = listOf("\"perfil-trocar\"", "\"perfil-marca\"")),
        Ponto("PlacarActivity.kt", "as medidas são lidas no fundo", tem = listOf("Fundo.rodar(\"placar-ler\")")),
        Ponto("RelatarProblemaActivity.kt", "os dados do relato são lidos no fundo", tem = listOf("Fundo.rodar(\"relatar-dados\")")),
        Ponto("RecadoVideoActivity.kt", "a lista de vídeos é lida no fundo", tem = listOf("Fundo.rodar(\"recado-lista\")"),
            naoTem = listOf(Regex("""RecadoVideo\.(lista|apagar)\(this"""))),
        Ponto("ConfigAccountTab.kt", "apagar e cadastrar conta de TV no executor",
            naoTem = listOf(Regex("""\{ _, _ ->\s*\n\s*PlayerArmazem\.apagar\("""), Regex("""val r = PlayerArmazem\.adicionar\(this, nome\.text"""))),
        Ponto("GravacoesActivity.kt", "pendrive e pasta da rede lidos no fundo",
            naoTem = listOf(Regex("""problemaPendrive\(this\)"""), Regex("""MidiaArmazem\.(contas|conta)\(this"""))),
        Ponto("PlayerOptions.kt", "o porquê do pendrive é lido no fundo", naoTem = listOf(Regex("""problemaPendrive\(this\)"""))),
        Ponto("SonsCruz.kt", "os sons são criados e tocados na linha própria", tem = listOf("HandlerThread(\"sons-cruz\"", "mao.post { tocarAqui(")),
    )

    @Test fun trabalhoDeDiscoFicaForaDaTela() {
        val falhas = ArrayList<String>()
        for (p in pontos) {
            val texto = CodeSource.file(p.arquivo).readText()
            p.tem.filter { it !in texto }.forEach { falhas += "${p.arquivo}: falta `$it` (${p.porque})" }
            p.naoTem.filter { it.containsMatchIn(texto) }.forEach { falhas += "${p.arquivo}: voltou `${it.pattern}` (${p.porque})" }
        }
        assertTrue("Disco/IPC de volta na thread da tela:\n" + falhas.joinToString("\n"), falhas.isEmpty())
    }

    /** Catálogo de filmes/séries: as listas escolhidas e as contas são lidas dentro do Fundo, não antes dele. */
    @Test fun catalogoLeAsListasNoFundo() {
        val t = CodeSource.file("CatalogActivity.kt").readText()
        val fundo = t.indexOf("Fundo.rodar(\"\$kind-fora\")")
        val leitura = t.indexOf("ServicosSync.catalogLists(this)")
        assertTrue("sincronizarFora: catalogLists dentro do Fundo", fundo >= 0 && leitura > fundo)
    }
}
