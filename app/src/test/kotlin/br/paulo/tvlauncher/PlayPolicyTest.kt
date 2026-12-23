package br.paulo.tvlauncher

import br.paulo.tvlauncher.mcp.McpPoder
import br.paulo.tvlauncher.mcp.McpPoder2
import br.paulo.tvlauncher.mcp.McpProtocolo
import br.paulo.tvlauncher.player.AddonsProtocolo
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Versão da Play enxuta (18/11/2026): o que sai da Play e a garantia de que a Sala não muda. */
class PlayPolicyTest {
    private val k = File("src/main/kotlin/br/paulo/tvlauncher")
    private fun fonte(nome: String) = CodeSource.file(nome).readText()

    @Test fun naPlayAsFerramentasTiradasSomem() {
        for (n in PlayPolicy.PLAY_REMOVED_MCP_TOOLS) {
            assertFalse(n, PlayPolicy.mcpToolAllowed(n, play = true))
            assertTrue(n, PlayPolicy.mcpToolAllowed(n, play = false))   // Sala e site: como sempre
        }
        assertTrue(PlayPolicy.PLAY_REMOVED_MCP_TOOLS.containsAll(PlayPolicy.AI_ACCESSIBILITY_TOOLS))
        assertTrue(PlayPolicy.mcpToolAllowed("controle_remoto", play = true))
        assertFalse(PlayPolicy.mcpToolAllowed("ver_tela", play = true))   // 03/12/2026: foto e texto da tela de outros apps para a IA
    }

    @Test fun naPlayAIaNaoUsaAcessibilidade() {
        assertFalse(PlayPolicy.aiMayUseAccessibility(play = true))
        assertTrue(PlayPolicy.aiMayUseAccessibility(play = false))
    }

    @Test fun versaoReservaTiraListasEAddonsDeStream() {
        assertTrue(!PlayPolicy.reserve)   // padrão: a Play completa
        try {
            PlayPolicy.reserve = true
            assertTrue(!PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, play = true))
            assertTrue(!PlayPolicy.allowed(PlayPolicy.Power.ADDON_STREAMS, play = true))
            for (p in PlayPolicy.KEPT_ON_PLAY - PlayPolicy.OFF_IN_RESERVE) assertTrue(p.name, PlayPolicy.allowed(p, play = true))
            assertTrue(PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, play = false))   // Sala e site: nada muda
        } finally { PlayPolicy.reserve = false }
        assertTrue(PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, play = true))
        // Só o build liga a reserva: a constante do build, escrita uma vez no onCreate do app.
        assertTrue(CodeSource.file("LauncherApp.kt").readText().contains("PlayPolicy.reserve = BuildConfig.PLAY_RESERVA"))
        assertTrue(File("../resources/build.gradle.kts").readText().contains("(play && project.hasProperty(\"playReserva\"))"))
    }

    @Test fun poderesSoForaDaPlay() {
        // Play completa (07/12/2026): só os poderes de KEPT_ON_PLAY existem na Play; a Sala e o site seguem com todos.
        for (p in PlayPolicy.Power.values()) {
            assertTrue(p.name, PlayPolicy.allowed(p, play = true) == (p in PlayPolicy.KEPT_ON_PLAY))
            assertTrue(p.name, PlayPolicy.allowed(p, play = false))
        }
        assertTrue(PlayPolicy.allowed(PlayPolicy.Power.READ_PAIRING_CODE, play = true))
        assertTrue(PlayPolicy.allowed(PlayPolicy.Power.DEVICE_OWNER_TRICK, play = true))
        assertFalse(PlayPolicy.allowed(PlayPolicy.Power.LEND_POWERS, play = true))
    }

    @Test fun asFerramentasTiradasExistemDeVerdade() {
        // Se alguém renomear a ferramenta, o filtro deixaria de pegar: o nome tem que continuar numa lista do MCP.
        val nomes = (McpPoder.LISTA + McpPoder2.LISTA).map { it.optString("name") }.toSet()
        // executar_shell e test_mute são montadas em McpFerramentas (não nas listas): confere pelo código-fonte.
        assertTrue(fonte("McpFerramentas.kt").contains("ferramenta(\"executar_shell\""))
        assertTrue(fonte("McpFerramentas.kt").contains("ferramenta(\"test_mute\""))
        assertTrue(fonte("McpFerramentas.kt").contains("ferramenta(\"measuring\""))
        // ver_tela é montada em McpExtras (também fora das listas): idem.
        assertTrue(fonte("McpExtras.kt").contains("ferramenta(\"ver_tela\""))
        assertTrue(nomes.containsAll(PlayPolicy.PLAY_REMOVED_MCP_TOOLS - "executar_shell" - "test_mute" - "measuring" - "ver_tela"))
    }

    @Test fun instrucoesDaPlayNaoCitamOQueSaiu() {
        for (ok in listOf(true, false)) {
            val play = McpProtocolo.instrucoes(ok, play = true)
            for (n in PlayPolicy.PLAY_REMOVED_MCP_TOOLS) assertFalse(n, play.contains(n))
            val sala = McpProtocolo.instrucoes(ok, play = false)
            assertTrue(sala.contains("tocar_elemento") && sala.contains("instalar_apk"))
        }
    }

    @Test fun cadaPortaConsultaARegra() {
        // Onde cada pedido chegaria ao poder: todas consultam a PlayPolicy (a lógica de cada uma é Android, sem teste JVM).
        assertTrue(fonte("McpFerramentas.kt").contains("if (!PlayPolicy.mcpToolAllowed(nome, BuildConfig.PLAY)) throw"))
        assertTrue(fonte("McpPoder.kt").contains("PlayPolicy.aiMayUseAccessibility(BuildConfig.PLAY) && DigitarNaTv.escrever"))
        assertTrue(fonte("PainelControle.kt").contains("!pelaIa || PlayPolicy.aiMayUseAccessibility(BuildConfig.PLAY)"))
        val usos = mapOf(
            PlayPolicy.Power.INSTALL_APK to listOf("PainelApps.kt"),
            PlayPolicy.Power.FREEZE_APPS to listOf("Congelar.kt"),
            PlayPolicy.Power.LEND_POWERS to listOf("ShizukuEmbutido.kt", "DonoEmprestado.kt"),
            PlayPolicy.Power.READ_PAIRING_CODE to listOf("PareamentoNaTv.kt"),
            PlayPolicy.Power.LIVE_TV_LISTS to listOf("PlayerArmazem.kt", "ConfigAccountTab.kt", "PanelAccounts.kt", "Gravacoes.kt"),
            PlayPolicy.Power.ADDON_STREAMS to listOf("AddonsTv.kt", "AddonsProtocolo.kt"),
            PlayPolicy.Power.HOME_VPN to listOf("PrivilegioDO.kt", "ConfigHomeNetworkTab.kt"),
            PlayPolicy.Power.OFFICIAL_CATALOG to listOf("CatalogoOficialConfig.kt"),
            PlayPolicy.Power.DEVICE_OWNER_TRICK to listOf("VirarDono.kt", "BoasVindasActivity.kt", "Recursos.kt"),
            PlayPolicy.Power.OFFICIAL_SHIZUKU_START to listOf("ConfigParentalTab.kt"),
            PlayPolicy.Power.DELEGATE_OWNER_SCOPES to listOf("ConfigParentalTab.kt"),
            PlayPolicy.Power.FREEZE_AS_OWNER to listOf("PlayPolicy.kt"),
        )
        assertTrue(usos.keys == PlayPolicy.Power.values().toSet())
        for ((p, arquivos) in usos) for (a in arquivos) assertTrue("$a sem $p", fonte(a).contains("PlayPolicy.Power.${p.name}"))
    }

    @Test fun manifestoDaPlayTiraOsServidoresDeEmprestimo() {
        val m = File("src/play/AndroidManifest.xml").readText()
        for (c in listOf(".ProvedorShizuku", ".PedidoShizukuActivity", ".ProvedorDhizuku", ".PedidoDhizukuActivity", ".ServicoUsuarioDhizuku"))
            assertTrue(c, Regex("""android:name="${Regex.escape(c)}"\s+tools:node="remove"""").containsMatchIn(m))
    }

    @Test fun listasNaPlaySoDepoisDosTermos() {
        // Play completa (07/12/2026): lista de canais só entra com o "Concordo"; a barreira fica no ponto único.
        assertTrue(PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, play = true))
        assertTrue(fonte("PlayerArmazem.kt").contains("if (!ListTerms.given(ctx)) return Result.failure"))
        assertTrue(fonte("ConfigAccountTab.kt").contains("ListTerms.given(this)"))
        // Conta que já existe (a da Sala, backup restaurado) nunca para de tocar: só CADASTRAR passa pelos termos. Nenhum
        // caminho de leitura (fontes, canais, player) consulta ListTerms, e fora da Play o aceite vale sempre.
        assertTrue(fonte("PlayerArmazem.kt").split("ListTerms.").size - 1 == 1)
        assertTrue(fonte("ListTerms.kt").contains("!BuildConfig.PLAY ||"))
        for (leitor in listOf("PlayerCarga.kt", "PlayerDados.kt")) assertFalse(leitor, fonte(leitor).contains("ListTerms"))
        val m = File("src/main/AndroidManifest.xml").readText()
        assertTrue(m.contains("android:name=\".ListasTermosActivity\""))
        // O manifesto da Play não pode mais tirar a gravação nem os atalhos de voz de Filmes/Séries.
        val p = File("src/play/AndroidManifest.xml").readText()
        for (c in listOf(".GravacaoServico", ".VozFilmes", ".VozSeries", "FOREGROUND_SERVICE_DATA_SYNC")) assertFalse(c, p.contains(c + "\" tools:node=\"remove\""))
    }

    @Test fun addonsNaPlayTemStreamAtrasDoAceiteESemNenhumSugerido() {
        // Play completa (08/12/2026): `stream` existe, mas só do add-on que a pessoa instala, depois do aceite; reserva tira.
        assertTrue(AddonsProtocolo.recursosUteis(play = true).containsAll(listOf("catalog", "meta", "stream", "subtitles")))
        assertTrue("stream" in AddonsProtocolo.recursosUteis(play = false))
        assertTrue(fonte("AddonsTv.kt").contains("(BuildConfig.PLAY && !aceitou(ctx))"))
        assertTrue(PlayPolicy.Power.ADDON_STREAMS in PlayPolicy.OFF_IN_RESERVE)
    }

    @Test fun painelEscondeATvAoVivoNaPlay() {
        val p = File("src/main/assets/painel")
        assertTrue(File(p, "app.js").readText().contains("r.existe === false"))
        assertTrue(File(p, "primeira.js").readText().contains("pularTvSeNaoExiste"))
    }
}
