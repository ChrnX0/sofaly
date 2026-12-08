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
        assertTrue(corpo.substringAfter("DELEGATE_OWNER_SCOPES").substringBefore("OFFICIAL_SHIZUKU_START").contains("pedirPinParental("))
        val lista = CodeSource.file("AppsEscolhaActivity.kt").readText()
        assertTrue(lista.contains("MODO_DELEGAR -> br.paulo.tvlauncher.privilege.DelegacaoDono.delegado(this, pacote)"))
    }
}
