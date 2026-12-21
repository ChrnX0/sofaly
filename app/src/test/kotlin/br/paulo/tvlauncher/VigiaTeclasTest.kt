package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.Home
import br.paulo.tvlauncher.home.HomeDesvio
import br.paulo.tvlauncher.privilege.Privilegio
import br.paulo.tvlauncher.privilege.Privilegio.VigiaTeclas
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 08/12/2026, Sala: depois de instalar a v491001 a TV ficou na HOME do Google, sem as teclas do controle e sem o MCP.
 * O serviço de teclas pode ficar "na lista mas desligado" (Android 14, crashed) e o MCP só subia com ele ou no boot.
 */
class VigiaTeclasTest {
    @Test fun alternarMexeSoNaNossaEntrada() {
        val nosso = "tv.sofaly.launcher/br.paulo.tvlauncher.AutorizaShizukuService"
        val eh: (String) -> Boolean = { it == nosso || it == "tv.sofaly.launcher/.X" }
        // lista relida na hora de gravar: o serviço que outro app ligou nesse meio tempo (b/.B) continua
        assertEquals("a/.A:b/.B", Privilegio.listaSemNosso("a/.A:$nosso:b/.B", eh))
        assertEquals("", Privilegio.listaSemNosso(nosso, eh))
        assertEquals("a/.A:b/.B:$nosso", Privilegio.listaComNosso("a/.A:b/.B", nosso, eh))
        assertEquals(nosso, Privilegio.listaComNosso("", nosso, eh))
        // já está (até na forma curta): não regrava nada
        assertEquals("tv.sofaly.launcher/.X:a/.A", Privilegio.listaComNosso("tv.sofaly.launcher/.X:a/.A", nosso, eh))
    }

    @Test fun ligadoNaoMexe() {
        assertEquals(VigiaTeclas.NADA, Privilegio.acaoVigiaTeclas(listado = true, conectado = true, msDesdeUltimaAlternada = null))
    }

    @Test fun foraDaListaPoeDeVolta() {
        assertEquals(VigiaTeclas.ADICIONAR, Privilegio.acaoVigiaTeclas(listado = false, conectado = false, msDesdeUltimaAlternada = 1_000))
    }

    @Test fun naListaMasDesligadoAlternaUmaVezACada10Min() {
        assertEquals(VigiaTeclas.ALTERNAR, Privilegio.acaoVigiaTeclas(true, false, null))
        assertEquals(VigiaTeclas.NADA, Privilegio.acaoVigiaTeclas(true, false, 60_000))
        assertEquals(VigiaTeclas.ALTERNAR, Privilegio.acaoVigiaTeclas(true, false, Privilegio.INTERVALO_ALTERNAR_TECLAS_MS))
    }

    @Test fun aoConectarNoBootTrazANossaHome() {
        val lx = "com.google.android.apps.tv.launcherx"
        assertEquals(HomeDesvio.AposAtualizar.TROCAR, HomeDesvio.aoConectar(8_000, 0, true, lx, 0))
        assertEquals(HomeDesvio.AposAtualizar.ESPERAR, HomeDesvio.aoConectar(8_000, 0, true, null, 0))
        assertEquals(HomeDesvio.AposAtualizar.DEIXAR, HomeDesvio.aoConectar(8_000, 0, true, "com.netflix.ninja", 0))
    }

    @Test fun aoConectarForaDoBootSoComMarca() {
        val lx = "com.google.android.apps.tv.launcherx"
        val tarde = HomeDesvio.JANELA_BOOT_MS + 3_600_000
        // processo renasceu por falta de memória com alguém no Gemini (launcherx): não mexe
        assertEquals(HomeDesvio.AposAtualizar.DEIXAR, HomeDesvio.aoConectar(tarde, 0, true, lx, 0))
        // depois de instalar ou de o vigia religar o serviço: confere
        assertEquals(HomeDesvio.AposAtualizar.TROCAR, HomeDesvio.aoConectar(tarde, tarde + 60_000, true, lx, 0))
    }

    @Test fun aFrentePelosEventosDeUsoSoVaiAteAUltimaTelaAberta() {
        val lx = "com.google.android.apps.tv.launcherx"
        val abriu = android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED
        val pausou = android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED
        val parou = android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED
        assertEquals(null, HomeDesvio.frenteDosEventos(emptyList()))
        // boot da Sala: só a HOME do Google abriu
        assertEquals(lx, HomeDesvio.frenteDosEventos(listOf(lx to abriu)))
        // alguém abriu outro app depois dela: não é mais o launcherx
        assertEquals("com.netflix.ninja", HomeDesvio.frenteDosEventos(listOf(lx to abriu, lx to pausou, "com.netflix.ninja" to abriu)))
        // a última tela aberta já saiu: ninguém (confere pela janela)
        assertEquals(null, HomeDesvio.frenteDosEventos(listOf(lx to abriu, lx to parou)))
        // pausar outro pacote não apaga quem está na frente
        assertEquals(lx, HomeDesvio.frenteDosEventos(listOf("com.netflix.ninja" to abriu, lx to abriu, "com.netflix.ninja" to parou)))
    }

    @Test
    fun janelaDeUsoAceitaEventoComHoraAFrenteDoRelogio() {
        // Boot da Sala 08/12: o resume do launcherx entra nos eventos com hora alguns segundos depois do agora.
        val agora = 1_765_000_000_000L
        val (de, ate) = HomeDesvio.janelaDeUso(agora)
        val eventoAdiantado = agora + 8_000
        assertTrue(eventoAdiantado in de..ate)
        assertTrue(agora - 5 * 60_000 in de..ate)
        assertEquals(HomeDesvio.USO_JANELA_MS, agora - de)
    }

    @Test
    fun tituloDaJanelaDizLauncherxSoComORotuloDaHomeDele() {
        // Sala 08/12: a janela da HomeActivity do launcherx tem título "Página inicial" (rótulo dela); a nossa, "Sofaly".
        assertEquals(Home.LAUNCHERX, HomeDesvio.frentePeloTitulo("Página inicial", "Página inicial", "Sofaly"))
        assertEquals(Home.LAUNCHERX, HomeDesvio.frentePeloTitulo(" Página inicial ", "Página inicial", "Sofaly"))
        assertEquals(null, HomeDesvio.frentePeloTitulo("Sofaly", "Página inicial", "Sofaly"))
        // Boot da Sala 10/12: a nossa janela já na frente decide pelo título (DEIXAR), sem cair nos eventos de uso atrasados.
        assertEquals("tv.sofaly.launcher", HomeDesvio.frentePeloTitulo("Sofaly", "Página inicial", "Sofaly", "tv.sofaly.launcher"))
        assertEquals(HomeDesvio.AposAtualizar.DEIXAR, HomeDesvio.depoisDeAtualizar(true, "tv.sofaly.launcher", 0))
        assertEquals(null, HomeDesvio.frentePeloTitulo("Sofaly", "Sofaly", "Sofaly", "tv.sofaly.launcher"))
        assertEquals(null, HomeDesvio.frentePeloTitulo("YouTube", "Página inicial", "Sofaly"))
        assertEquals(null, HomeDesvio.frentePeloTitulo(null, "Página inicial", "Sofaly"))
        assertEquals(null, HomeDesvio.frentePeloTitulo("", "", "Sofaly"))
        assertEquals(null, HomeDesvio.frentePeloTitulo("Página inicial", null, "Sofaly"))
        // Rótulos iguais: não dá para saber de quem é a janela, confere pelo caminho lento.
        assertEquals(null, HomeDesvio.frentePeloTitulo("Início", "Início", "Início"))
    }

    @Test fun tituloDaFrenteUsaOTopoSoSemJanelaAtiva() {
        val dele = HomeDesvio.Janela(false, true, "Página inicial")
        val nossa = HomeDesvio.Janela(false, true, "Sofaly")
        // Ativa de app: vale ela, mesmo abaixo de outra.
        assertEquals("Sofaly" to false, HomeDesvio.tituloDaFrente(listOf(dele, nossa.copy(ativa = true))))
        // Nenhuma ativa (boot com a TV dormindo antes): a de app do topo, marcada como do topo.
        assertEquals("Página inicial" to true, HomeDesvio.tituloDaFrente(listOf(HomeDesvio.Janela(false, false, "barra"), dele, nossa)))
        // Algo que não é app está ativo (teclado, diálogo): não chuta.
        assertEquals(null to false, HomeDesvio.tituloDaFrente(listOf(HomeDesvio.Janela(true, false, "teclado"), dele)))
        assertEquals(null to true, HomeDesvio.tituloDaFrente(emptyList()))
    }

    @Test fun foraDoBootNemPerguntaQuemEstaNaFrente() {
        assertTrue(HomeDesvio.confereAoConectar(8_000, 0))
        assertTrue(!HomeDesvio.confereAoConectar(HomeDesvio.JANELA_BOOT_MS, 0))
        assertTrue(HomeDesvio.confereAoConectar(HomeDesvio.JANELA_BOOT_MS + 1, HomeDesvio.JANELA_BOOT_MS + 60_000))
        val home = CodeSource.file("Home.kt").readText()
        val conferir = home.substringAfter("private fun conferirFrente(").substringBefore("s.rootInActiveWindow")
        assertTrue("a janela confere antes de perguntar a outro processo", conferir.contains("HomeDesvio.confereAoConectar("))
        assertTrue("o launcherx pelos eventos de uso vem antes da janela", conferir.contains("frentePeloUso(ctx)"))
        // Reboot da v491473: o título acertou e o uso não; o uso só roda quando o título não decide.
        assertTrue("o título vem antes dos eventos de uso",
            conferir.indexOf("frentePeloTitulo(ctx, servico)") in 0 until conferir.indexOf("frentePeloUso(ctx)"))
    }

    @Test fun depoisDeInstalarSobeOAcessoDeForaSemEsperarOServico() {
        val src = CodeSource.file("AtualizadoReceiver.kt").readText()
        val antesDoSegurar = src.substringBefore("if (!Home.segurarHome(ctx)) return")
        for (x in listOf("McpServidor.ajustar", "TunelTailscale.ajustar", "PainelWeb.ajustar", "RelayTv.ajustar",
                "Privilegio.vigiarServicoTeclas"))
            assertTrue("$x precisa vir antes do segurarHome", antesDoSegurar.contains(x))
        val servico = CodeSource.file("AutorizaShizukuService.kt").readText()
        assertTrue(servico.contains("Home.aoConectarServico(this)"))
        // Boot da Sala (08/12/2026): a HOME é pedida antes de painel/MCP/vigias, que esperam o 1º quadro dela.
        val conectar = servico.substringAfter("override fun onServiceConnected()").substringBefore("private fun ligarResto()")
        assertTrue("a HOME vem primeiro no onServiceConnected", conectar.contains("Home.aoConectarServico(this)"))
        for (x in listOf("PainelWeb.ajustar", "McpServidor.ajustar", "AvisoChuva.vigiar"))
            assertTrue("$x vai para o ligarResto, depois da HOME", !conectar.contains(x))
        assertTrue(conectar.contains("AfterFirstFrame.run(ESPERA_HOME_MS)"))
        // Abertura a frio (A/B da G, 08/12/2026): sem HOME pedida, ligarResto também espera o quadro (~100 ms fora dele).
        assertEquals("ligarResto só pelo AfterFirstFrame", 1, Regex("ligarResto\\(\\)").findAll(conectar).count())
        assertTrue(conectar.contains("AfterFirstFrame.run(ESPERA_HOME_MS) { if (instancia === this) ligarResto() }"))
        assertTrue(CodeSource.file("BootReceiver.kt").readText().contains("Home.aoConectarServico(context)"))
    }

    @Test fun bootReceiverDeixaORestoParaDepoisDaHome() {
        // Reboot real da v491381 (08/12/2026): o BOOT_COMPLETED tomou 1,5 s da fila principal antes do 1º quadro da HOME.
        val src = CodeSource.file("BootReceiver.kt").readText()
        val receber = src.substringAfter("override fun onReceive(").substringBefore("private fun ligarResto(")
        assertTrue(receber.contains("Home.aoConectarServico(context)"))
        assertTrue(receber.contains("AfterFirstFrame.run(ESPERA_HOME_MS)"))
        for (x in listOf("PainelWeb.ajustar", "McpServidor.ajustar", "Rotinas.agendar", "TvShell.ensure", "StartupApp.aoReiniciar",
                "Despertador.agendar", "religarDepuracaoSemFio"))
            assertTrue("$x espera o 1º quadro da HOME", !receber.contains(x) && src.contains(x))
    }

    @Test fun naoPedeAHomeDuasVezesSeguidas() {
        assertTrue(!HomeDesvio.pediuHaPouco(5_000, 0))
        assertTrue(HomeDesvio.pediuHaPouco(7_000, 2_600))
        assertTrue(HomeDesvio.pediuHaPouco(2_600, 2_600))
        assertTrue(!HomeDesvio.pediuHaPouco(2_600 + HomeDesvio.PEDIDO_VALE_MS, 2_600))
    }

    @Test fun pedeAHomeCedoUmaVezPorBootSoComoDono() {
        val sim = { true }; val nao = { false }
        assertTrue(HomeDesvio.pedirCedo(30_000, 7, 6, sim, sim))
        assertTrue("mesmo boot (processo renasceu): não", !HomeDesvio.pedirCedo(30_000, 7, 7, sim, sim))
        assertTrue("sem BOOT_COUNT: não", !HomeDesvio.pedirCedo(30_000, -1, 6, sim, sim))
        assertTrue("fora do começo do boot: não", !HomeDesvio.pedirCedo(HomeDesvio.JANELA_BOOT_MS, 7, 6, sim, sim))
        assertTrue("HOME devolvida ou launcherx desligado: não", !HomeDesvio.pedirCedo(30_000, 7, 6, nao, sim))
        assertTrue("sem ser dono o Android descarta o pedido: não", !HomeDesvio.pedirCedo(30_000, 7, 6, sim, nao))
        var perguntou = false
        HomeDesvio.pedirCedo(30_000, 7, 7, { perguntou = true; true }, { perguntou = true; true })
        assertTrue("só pergunta a outro processo se o resto passou", !perguntou)
        // Ligação: o onCreate do processo principal pede fora da fila; o religar do serviço com a HOME já pedida adia o resto.
        val app = CodeSource.file("LauncherApp.kt").readText()
        assertTrue(app.contains("if (bootNovo()) br.paulo.tvlauncher.Fundo.rodar(\"home-cedo\") {"))
        // A cortina do boot começa no attachBaseContext (antes dos ContentProviders) e sai se o pedido cedo desistir.
        val anexo = app.substringAfter("override fun attachBaseContext(").substringBefore("\n    }")
        assertTrue(anexo.contains("BootCurtain.show(base)") && anexo.contains("getProcessName() == base.packageName") && anexo.contains("bootNovo(base)"))
        assertTrue(app.contains("Home.pedirCedoNoBoot(this) { br.paulo.tvlauncher.home.BootCurtain.cancel() }"))
        val cedo = CodeSource.file("Home.kt").readText().substringAfter("fun pedirCedoNoBoot(").substringBefore("home_cedo_dono")
        assertTrue("desistiu = a cortina sai", cedo.contains("desistiu()"))
        assertTrue("só no boot: relógio e BOOT_COUNT antes de criar a tarefa", app.contains("Settings.Global.BOOT_COUNT, -1) >= 0"))
        val conferir = CodeSource.file("Home.kt").readText().substringAfter("private fun conferirFrente(").substringBefore("val launcherxLigado")
        assertTrue("HOME já pedida = o serviço espera o 1º quadro dela",
            conferir.substringAfter("HomeDesvio.pediuHaPouco(agora, homePedidaEm)").substringBefore("}").contains("return true"))
    }
}
