package br.paulo.tvlauncher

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

    @Test fun depoisDeInstalarSobeOAcessoDeForaSemEsperarOServico() {
        val src = CodeSource.file("AtualizadoReceiver.kt").readText()
        val antesDoSegurar = src.substringBefore("if (!Home.segurarHome(ctx)) return")
        for (x in listOf("McpServidor.ajustar", "TunelTailscale.ajustar", "PainelWeb.ajustar", "RelayTv.ajustar",
                "Privilegio.vigiarServicoTeclas"))
            assertTrue("$x precisa vir antes do segurarHome", antesDoSegurar.contains(x))
        assertTrue(CodeSource.file("AutorizaShizukuService.kt").readText().contains("Home.aoConectarServico(this)"))
        assertTrue(CodeSource.file("BootReceiver.kt").readText().contains("Home.aoConectarServico(context)"))
    }
}
