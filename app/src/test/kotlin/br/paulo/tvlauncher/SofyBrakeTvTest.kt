package br.paulo.tvlauncher

import br.paulo.tvlauncher.observer.ObserverCore
import br.paulo.tvlauncher.observer.ObserverCore.Level
import br.paulo.tvlauncher.observer.SofyBrakeTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** O freio com o relógio da TV: a tecla vem em tempo desde o boot e o resto em relógio de parede. */
class SofyBrakeTvTest {
    private val agora = 1_795_000_000_000L
    private val boot = 50_000_000L   // elapsedRealtime agora

    private fun ctx(tecla: Long, tela: Boolean = true, som: Boolean = false, mesma: Long = 0L) =
        SofyBrakeTv.context(agora, boot, tecla, tela, som, mesma)

    @Test fun teclaViraRelogioDeParede() {
        assertEquals(agora - 10 * 60_000L, ctx(tecla = boot - 10 * 60_000L).lastKeyAt)
    }

    @Test fun semTeclaVistaContaComoAgora() {
        // Processo acabou de subir: com a tela acesa espera, não corta.
        assertEquals(agora, ctx(tecla = 0L).lastKeyAt)
        assertNotNull(ObserverCore.blockedBy(Level.FULL, Level.FULL, ctx(tecla = 0L)))
        assertNull(ObserverCore.blockedBy(Level.FULL, Level.FULL, ctx(tecla = 0L, tela = false)))
    }

    @Test fun protetorComMusicaSegura() {
        // Protetor aberto (TV "parada" para o plano) mas tocando música: não reinicia.
        assertNotNull(ObserverCore.blockedBy(Level.FULL, Level.FULL, ctx(tecla = boot - 3 * 3_600_000L, som = true)))
        assertNull(ObserverCore.blockedBy(Level.FULL, Level.FULL, ctx(tecla = boot - 3 * 3_600_000L)))
    }

    @Test fun teclaNoFuturoNaoQuebra() {
        assertEquals(agora, ctx(tecla = boot + 5_000L).lastKeyAt)
    }
}
