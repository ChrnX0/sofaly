package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * O componente do Device Owner montado por nome (AppIdentity.admin, para o código fora do :app) tem de ser a classe
 * AdminReceiver de verdade: outro nome faria toda chamada do DevicePolicyManager falhar.
 */
class AppIdentityAdminTest {
    @Test fun nomeDoAdminEhAClasseDeVerdade() {
        assertEquals(AdminReceiver::class.java.name, AppIdentity.ADMIN_CLASS)
        assertEquals("br.paulo.tvlauncher.AdminReceiver", AppIdentity.ADMIN_CLASS)
    }

    @Test fun nomeDoProtetorEhAClasseDeVerdade() {
        assertEquals(ProtetorTela::class.java.name, TvScreensaver.CLASS_NAME)
    }
}
