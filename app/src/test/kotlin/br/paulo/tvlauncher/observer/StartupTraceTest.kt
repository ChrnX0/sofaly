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

    /** O 1º quadro em fases (FrameMetrics, 11/12/2026): cada fase termina onde a anterior terminou mais a duração dela. */
    @Test fun fasesDoQuadroEmInstantes() {
        val ms = 1_000_000L
        val r = StartupTrace.instantesDasPartes(5_400 * ms, listOf("q_animacao" to 30 * ms, "q_medir_layout" to 100 * ms,
            "q_sync" to -1L), inicioProcessoMs = 5_000)
        assertEquals(listOf("q_animacao 30ms" to 430L, "q_medir_layout 100ms" to 530L, "q_sync 0ms" to 530L), r)
    }

    /** A amostragem da pilha: a folha (2 chamadas do topo) e o 1º código nosso com o que ele pediu ao sistema. */
    @Test fun chavesDaPilhaDaThreadPrincipal() {
        val pilha = listOf("android.text.StaticLayout" to "generate", "android.widget.TextView" to "onMeasure",
            "a.b.c" to "onMeasure", "android.view.View" to "measure", "android.view.Choreographer" to "doFrame")
        assertEquals(listOf("[quadro] folha StaticLayout.generate < TextView.onMeasure", "[quadro] nosso TextView.onMeasure < a.b.c.onMeasure"),
            StartupTrace.chavesDaPilha(pilha, "[quadro]"))
        assertEquals(listOf("[fila] folha MessageQueue.nativePollOnce"),
            StartupTrace.chavesDaPilha(listOf("android.os.MessageQueue" to "nativePollOnce"), "[fila]"))
        assertEquals(listOf("[fila] folha y.z < Looper.loop", "[fila] nosso x.y.z"),
            StartupTrace.chavesDaPilha(listOf("x.y" to "z", "android.os.Looper" to "loop"), "[fila]"))
    }

    /** Depois do 1º quadro (11/12/2026): a fase da amostra diz se a pilha é de antes ou depois dele. */
    @Test fun faseAntesEDepoisDoQuadro() {
        assertEquals("[quadro]", StartupTrace.fase(noQuadro = true, depoisDoQuadro = false))
        assertEquals("[fila]", StartupTrace.fase(noQuadro = false, depoisDoQuadro = false))
        assertEquals("[depois quadro]", StartupTrace.fase(noQuadro = true, depoisDoQuadro = true))
        assertEquals("[depois fila]", StartupTrace.fase(noQuadro = false, depoisDoQuadro = true))
    }

    /** As mensagens lentas depois do 1º quadro ganham seção própria no relatório; sem nenhuma, nada aparece. */
    @Test fun secaoDepoisDoQuadro() {
        assertEquals("", StartupTrace.textoDepois(emptyList()))
        val t = StartupTrace.textoDepois(listOf("fila Handler X 3300ms" to 10_250L))
        assertTrue(t, t.contains("depois do 1º quadro") && t.contains("fila Handler X 3300ms") && t.contains("10250 ms"))
    }
}
