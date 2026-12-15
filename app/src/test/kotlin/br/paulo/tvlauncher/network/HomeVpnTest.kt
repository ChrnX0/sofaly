package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.CodeSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** VPN da casa (01/12/2026): a família escolhe o app de VPN; o launcher só desfaz o que ele mesmo fixou. */
class HomeVpnTest {
    @Test fun listaSemRepetidoNemONosso() {
        assertEquals(listOf("com.celzero.bravedns", "com.wireguard.android"),
            HomeVpn.vpnPackages(listOf("com.wireguard.android", "tv.sofaly.launcher", "com.celzero.bravedns", "", "com.wireguard.android"), "tv.sofaly.launcher"))
    }

    @Test fun okDaAVolta() {
        val vpns = listOf("a.vpn", "b.vpn")
        assertEquals("a.vpn", HomeVpn.next("", vpns))
        assertEquals("b.vpn", HomeVpn.next("a.vpn", vpns))
        assertEquals("", HomeVpn.next("b.vpn", vpns))
        // escolhida e depois desinstalada: volta para "nenhuma" em vez de travar
        assertEquals("", HomeVpn.next("sumiu.vpn", emptyList()))
        assertEquals("a.vpn", HomeVpn.next("sumiu.vpn", vpns))
        // B recusou: partindo dela o OK chega a C e depois a "nenhuma" (antes voltava para A e caía em B sempre)
        val tres = listOf("a.vpn", "b.vpn", "c.vpn")
        assertEquals("c.vpn", HomeVpn.next("b.vpn", tres))
        assertEquals("", HomeVpn.next("c.vpn", tres))
    }

    @Test fun planoSoMexeNoQueENosso() {
        assertEquals("a.vpn", HomeVpn.plan("a.vpn", "", null))          // fixar a escolhida
        assertNull(HomeVpn.plan("a.vpn", "a.vpn", "a.vpn"))             // já está: não mexe
        assertEquals("b.vpn", HomeVpn.plan("b.vpn", "a.vpn", "a.vpn"))  // troca
        assertEquals("", HomeVpn.plan("", "a.vpn", "a.vpn"))            // "nenhuma": tira a que nós fixamos
        assertNull(HomeVpn.plan("", "a.vpn", "outra.vpn"))              // a pessoa trocou no Android: não tocar
        assertNull(HomeVpn.plan("", "", "outra.vpn"))                   // nunca fixamos: não tocar
        assertNull(HomeVpn.plan("", "", null))
    }

    @Test fun soListaQuemAceitaSempreAtiva() {
        val n = android.os.Build.VERSION_CODES.N
        assertTrue("sem meta-data: aceita", HomeVpn.aceitaSempreAtiva(null, n))
        assertTrue("meta-data true: aceita", HomeVpn.aceitaSempreAtiva(true, 34))
        assertFalse("meta-data false: recusa", HomeVpn.aceitaSempreAtiva(false, 34))
        assertFalse("mira antes do Android 7: recusa", HomeVpn.aceitaSempreAtiva(null, n - 1))
        assertFalse("sem targetSdk lido (0): recusa", HomeVpn.aceitaSempreAtiva(true, 0))
    }

    @Test fun vpnFixaSaiuDoCodigo() {
        assertFalse(CodeSource.file("Config.kt").readText().contains("const val VPN_FIXA"))
        val doDono = CodeSource.file("PrivilegioDO.kt").readText()
        assertTrue(doDono.contains("PlayPolicy.allowed(PlayPolicy.Power.HOME_VPN, BuildConfig.PLAY)"))
        assertTrue(doDono.contains("aplicarVpnDaCasa(ctx)"))
        // sem lockdown: se a VPN cair, a TV segue com internet
        assertFalse(doDono.contains("setAlwaysOnVpnPackage(admin, pacote, true"))
    }

    @Test fun semVpnCompativelALinhaDizOQueFazer() {
        // caça 03/12/2026: com Device Owner e nenhum app de VPN que aceite "sempre ativa", o OK voltava calado
        val tela = CodeSource.file("ConfigHomeNetworkTab.kt").readText()
        assertTrue(tela.contains("if (instaladas.isEmpty() && HomeVpn.chosen(this).isEmpty()) { linhaVpn.detalhe(getString(R.string.cl_vpn_nenhuma_instalada)); return@linha }"))
        // na versão da Play a linha só mostra o estado: o aviso vem depois do corte do PlayPolicy
        assertTrue(tela.indexOf("if (!podeFixar) return@linha") in 0 until tela.indexOf("R.string.cl_vpn_nenhuma_instalada"))
        // em todas as línguas que já têm o aviso de Device Owner
        val pastas = java.io.File(CodeSource.repo, "app/src/main/res").listFiles().orEmpty()
            .map { java.io.File(it, "strings_config.xml") }.filter { it.isFile && it.readText().contains("name=\"cl_vpn_precisa_dono\"") }
        assertTrue(pastas.size > 2)
        for (xml in pastas) assertTrue(xml.parentFile.name, xml.readText().contains("<string name=\"cl_vpn_nenhuma_instalada\">"))
    }

    @Test fun revisaoDo840() {
        // 1) a linha mostra o que está fixado de fato e só lista quem aceita "sempre ativa"
        val tela = CodeSource.file("ConfigHomeNetworkTab.kt").readText()  // aba Casa e Rede (saiu da ConfigLauncherActivity no #867)
        // (TvOwner.pinnedVpn = PrivilegioDO.vpnFixada pelo CoreHooks; limpeza G, 02/12/2026: a tela usa o gancho)
        assertTrue(tela.contains("val p = TvOwner.pinnedVpn(this) ?: \"\""))
        // (limpeza G, 02/12/2026: aplicar também vai pelo gancho, TvOwner.applyHomeVpn = PrivilegioDO.aplicarVpnDaCasa)
        assertTrue(tela.contains("val fixou = TvOwner.applyHomeVpn(app)"))
        assertTrue(tela.contains("if (!fixou) HomeVpn.choose(app, anterior)"))
        assertTrue(CodeSource.file("CoreHooks.kt").readText().contains("override fun applyHomeVpn(ctx: Context) = PrivilegioDO.aplicarVpnDaCasa(ctx)"))
        // caça 02/12/2026: o OK seguinte parte da VPN que recusou, e sem Device Owner a linha diz o porquê
        assertTrue(tela.contains("HomeVpn.next(vpnRecusada.ifEmpty { anterior }, instaladas)"))
        assertTrue(tela.contains("if (!TvOwner.isOwner(this)) { linhaVpn.detalhe(getString(R.string.cl_vpn_precisa_dono))"))
        // 2) a trava de parar/limpar acompanha a troca, sem esperar o boot
        val doDono = CodeSource.file("PrivilegioDO.kt").readText()
        val f = doDono.substringAfter("fun aplicarVpnDaCasa").substringBefore("\n    }")
        assertTrue(f.contains("ExtrasDO.travarCriticos("))
        // 3) "nós fixamos" não viaja no backup
        assertTrue("home_vpn_local" in br.paulo.tvlauncher.backup.BackupCompleto.FORA_DE_PROPOSITO)
        assertFalse("home_vpn_local" in br.paulo.tvlauncher.backup.BackupCompleto.PREFS_EXTRAS)
    }
}
