package br.paulo.tvlauncher

import br.paulo.tvlauncher.privilege.VirarDono
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VirarDonoTest {
    // Saída real de `pm list users` na Sala (13/11/2026), com o nome do usuário 0 trocado.
    private val sala = "Users:\n\tUserInfo{0:Dono:4c13} running\n\tUserInfo{11:new_user:1010}\n"

    @Test fun usuariosExtrasSaoOsDiferentesDeZero() {
        assertEquals(listOf(11), VirarDono.usuariosExtras(sala))
        assertEquals(emptyList<Int>(), VirarDono.usuariosExtras("Users:\n\tUserInfo{0:Dono:c13} running\n"))
        assertEquals(emptyList<Int>(), VirarDono.usuariosExtras(""))
    }

    // Formato do AccountManagerService.dump (Android 14): contas primeiro, depois a lista de autenticadores.
    private fun dump(vararg tipos: String) = "Accounts: 1\n  Account {name=a, type=com.google}\n" +
        "RegisteredServicesCache: ${tipos.size} services\n" +
        tipos.joinToString("") { "  ServiceInfo: AuthenticatorDescription {type=$it}, ComponentInfo{x/y}, uid 1\n" }

    @Test fun soValeQuandoOAutenticadorDoGoogleSaiuDaLista() {
        assertFalse(VirarDono.googleAuthenticatorGone(dump("com.google", "com.outro")))
        assertTrue("a conta continuar listada não atrapalha", VirarDono.googleAuthenticatorGone(dump("com.outro")))
        assertFalse(VirarDono.googleAuthenticatorGone(dump("com.google.work", "com.google")))
        assertFalse(VirarDono.googleAuthenticatorGone(null))
        assertFalse(VirarDono.googleAuthenticatorGone("RegisteredServicesCache: services not loaded"))
    }

    @Test fun soSuccessContaComoCerto() {
        assertTrue(VirarDono.deuCerto("Success: Device owner set to package br.paulo.tvlauncher\nActive admin set to component {...}"))
        assertFalse(VirarDono.deuCerto("java.lang.IllegalStateException: Not allowed to set the device owner because there are already some accounts on the device."))
        assertFalse(VirarDono.deuCerto(null))
    }
}
