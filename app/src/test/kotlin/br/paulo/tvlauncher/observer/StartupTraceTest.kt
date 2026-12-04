package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Abertura a frio em etapas (EXTRAS abertura): cada etapa com o instante e quanto levou desde a anterior. */
class StartupTraceTest {
    @Test fun etapasComDiferenca() {
        val t = StartupTrace.texto(listOf("app_onCreate" to 180L, "app_pronto" to 260L, "home_1o_quadro" to 900L), completa = true)
        val linhas = t.lines()
        assertEquals(3, linhas.size)
        assertTrue(linhas[0], linhas[0].contains("180 ms") && linhas[0].contains("(+180)"))
        assertTrue(linhas[1], linhas[1].contains("260 ms") && linhas[1].contains("(+80)"))
        assertTrue(linhas[2], linhas[2].contains("900 ms") && linhas[2].contains("(+640)"))
    }

    @Test fun semQuadroAvisa() {
        assertTrue(StartupTrace.texto(listOf("app_onCreate" to 10L), completa = false).startsWith("abertura ainda sem"))
        assertTrue(StartupTrace.texto(emptyList(), completa = false).startsWith("sem etapas"))
    }

    /** A vigia da fila (abertura a frio, 04/12/2026): a linha do Looper vira "Handler callback código". */
    @Test fun resumoDaMensagemDaFila() {
        assertEquals("ActivityThread\$H transacao_tela",
            StartupTrace.resumoMensagem(">>>>> Dispatching to Handler (android.app.ActivityThread\$H) {8a3c2b1} null: 159"))
        assertEquals("ActivityThread\$H create_service",
            StartupTrace.resumoMensagem(">>>>> Dispatching to Handler (android.app.ActivityThread\$H) {8a3c2b1} null: 114"))
        assertEquals("Handler Home\$\$ExternalSyntheticLambda3 0",
            StartupTrace.resumoMensagem(">>>>> Dispatching to Handler (android.os.Handler) {1f} br.paulo.tvlauncher.Home\$\$ExternalSyntheticLambda3@77aa: 0"))
        assertEquals("?", StartupTrace.resumoMensagem("lixo"))
    }
}
