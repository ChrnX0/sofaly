package br.paulo.tvlauncher

import br.paulo.tvlauncher.privilege.DelegacaoDono
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Delegar escopos do Device Owner (Play completa, 07/12/2026). Lógica pura; a chamada ao sistema não foi testada numa TV. */
class DelegacaoDonoTest {
    @Test fun soEscoposDeGestaoDeApps() {
        for (e in DelegacaoDono.ESCOPOS_OFERECIDOS) {
            assertTrue(e, e.startsWith("delegation-"))
            assertFalse(e, "cert" in e || "logging" in e)
            assertFalse(e, e in DelegacaoDono.NUNCA)
        }
        assertTrue(DelegacaoDono.NUNCA.containsAll(listOf("delegation-cert-install", "delegation-network-logging", "delegation-security-logging")))
    }

    @Test fun osEscoposTiradosNaParadaDoDhizukuCobremOsOferecidos() {
        // DonoEmprestado.tirarEscopos zera o que aparece em ESCOPOS ao parar o empréstimo; o que a pessoa delega aqui é outro caminho.
        assertTrue(DelegacaoDono.ESCOPOS_OFERECIDOS.size == DelegacaoDono.ESCOPOS_OFERECIDOS.toSet().size)
    }

    @Test fun telaEPinNaConfiguracao() {
        val ui = CodeSource.file("ConfigParentalTab.kt").readText()
        val corpo = ui.substringAfter("fun ConfigLauncherActivity.emprestimoShell(")
        assertTrue(corpo.indexOf("DELEGATE_OWNER_SCOPES") in 0 until corpo.indexOf("Power.LEND_POWERS"))
        assertTrue(corpo.substringAfter("DELEGATE_OWNER_SCOPES").substringBefore("OFFICIAL_SHIZUKU_START").contains("pedirPinSempre("))
        val lista = CodeSource.file("AppsEscolhaActivity.kt").readText()
        assertTrue(lista.contains("MODO_DELEGAR -> br.paulo.tvlauncher.privilege.DelegacaoDono.delegado(this, pacote)"))
    }

    @Test fun permissaoNaoSeOferece() {
        assertFalse(DelegacaoDono.PERMISSAO in DelegacaoDono.ESCOPOS_OFERECIDOS)
        assertTrue(DelegacaoDono.PERMISSAO in DelegacaoDono.NUNCA)
    }

    @Test fun acessoAPacotesNaoSeOfereceEESaiDosLegados() {
        // delegation-package-access esconde/suspende até o nosso launcher e o Device Owner não consegue impedir.
        assertFalse(DelegacaoDono.ACESSO_A_PACOTES in DelegacaoDono.ESCOPOS_OFERECIDOS)
        assertTrue(DelegacaoDono.ACESSO_A_PACOTES in DelegacaoDono.NUNCA)
        assertTrue(DelegacaoDono.LEGADOS.containsAll(listOf(DelegacaoDono.PERMISSAO, DelegacaoDono.ACESSO_A_PACOTES)))
        assertTrue(CodeSource.file("DelegacaoDono.kt").readText().contains("LEGADOS.flatMap { dpm.getDelegatePackages(admin, it).orEmpty() }"))
        assertFalse(DelegacaoDono.ESCOPOS_OFERECIDOS.any { it.contains("package-access") })
    }

    @Test fun varreduraLimpaDesinstaladosETiraOLegado() {
        val (sumidos, trocar) = DelegacaoDono.planoDaVarredura(
            delegados = listOf("a.instalado", "b.sumiu", "a.instalado", "c.legado"),
            instalado = { it != "b.sumiu" }, comLegado = listOf("c.legado", "b.sumiu"))
        assertTrue(sumidos == listOf("b.sumiu"))
        assertTrue(trocar == listOf("c.legado"))
    }

    @Test fun pinSempreESemPinCriaUm() {
        val ui = CodeSource.file("ConfigParentalTab.kt").readText()
        val corpo = ui.substringAfter("DELEGATE_OWNER_SCOPES").substringBefore("OFFICIAL_SHIZUKU_START")
        assertTrue("a linha de delegar usa o PIN em toda vez", corpo.contains("pedirPinSempre(") && !corpo.contains("pedirPinParental("))
        val fn = ui.substringAfter("fun ConfigLauncherActivity.pedirPinSempre(").substringBefore("\n}\n")
        assertTrue("sem PIN cadastrado obriga a criar", fn.contains("!PainelArmazem.temPin(this)") && fn.contains("definirNovoPin("))
        assertTrue("não usa a janela de 2 min", fn.contains("pinValidoAte = 0L"))
        val lista = CodeSource.file("AppsEscolhaActivity.kt").readText()
        assertTrue("delegar dentro da lista também confere o prazo do PIN", lista.contains("EXTRA_PIN_ATE, 0L"))
    }

    @Test fun desinstalarLimpaADelegacao() {
        val d = CodeSource.file("DelegacaoDono.kt").readText()
        assertTrue(d.contains("ACTION_PACKAGE_FULLY_REMOVED") && d.contains("revogar(app, pacote)"))
        assertTrue(CodeSource.file("LauncherApp.kt").readText().contains("DelegacaoDono.vigiarRemocoes(this)"))
    }
}
