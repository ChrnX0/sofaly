package br.paulo.tvlauncher

import br.paulo.tvlauncher.privilege.OfficialShizuku
import br.paulo.tvlauncher.privilege.OfficialShizuku.Resultado
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ligar o Shizuku oficial pelo nosso shell (Play completa, 07/12/2026). A lógica pura; a partida real não foi testada numa TV. */
class OfficialShizukuTest {
    @Test fun comandoEhOMesmoDoComputador() {
        assertEquals("sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh", OfficialShizuku.comandoPartida())
    }

    @Test fun decideSemMentir() {
        assertEquals(Resultado.SEM_APP, OfficialShizuku.decidir(false, "sim", "ok"))
        assertEquals(Resultado.SEM_SHELL, OfficialShizuku.decidir(true, null, null))
        assertEquals(Resultado.SEM_SCRIPT, OfficialShizuku.decidir(true, "", null))
        assertEquals(Resultado.SEM_SHELL, OfficialShizuku.decidir(true, "sim\n", null))
        assertEquals(Resultado.INICIADO, OfficialShizuku.decidir(true, "sim\n", "info: shizuku_starter exit with 0"))
    }

    @Test fun soDoAndroid11EmDianteLigaOScript() {
        // No Android 10 outro app com armazenamento legado pode trocar o start.sh que o nosso shell executa.
        assertTrue(!OfficialShizuku.androidSeguro(29))
        assertTrue(OfficialShizuku.androidSeguro(30))
        assertTrue(OfficialShizuku.androidSeguro(34))
    }

    @Test fun naPlayValeEoServidorEmbutidoNao() {
        assertTrue(PlayPolicy.allowed(PlayPolicy.Power.OFFICIAL_SHIZUKU_START, play = true))
        assertTrue(!PlayPolicy.allowed(PlayPolicy.Power.LEND_POWERS, play = true))
        val ui = CodeSource.file("ConfigParentalTab.kt").readText()
        val corpo = ui.substringAfter("fun ConfigLauncherActivity.emprestimoShell(")
        assertTrue(corpo.indexOf("OFFICIAL_SHIZUKU_START") in 0 until corpo.indexOf("Power.LEND_POWERS"))
        assertTrue(corpo.contains("pedirPinParental(getString(R.string.cl_pin_liberar))"))
    }
}
