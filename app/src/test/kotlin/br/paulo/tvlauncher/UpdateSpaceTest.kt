package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Espaço para atualizar (caça 02/12/2026: a Sala tentava instalar 45 MB sem espaço, em laço). */
class UpdateSpaceTest {
    private val mb = 1024L * 1024

    @Test fun penDriveEconomizaUmaCopia() {
        assertEquals(45 * mb * 3 + UpdateSpace.MARGIN, UpdateSpace.needed(45 * mb, onPen = false))
        assertEquals(45 * mb * 2 + UpdateSpace.MARGIN, UpdateSpace.needed(45 * mb, onPen = true))
    }

    @Test fun salaCom140MbAlocaveis() {
        // Sem pen drive precisa de 167 MB; com pen drive, 122 MB.
        assertFalse(UpdateSpace.fits(45 * mb, onPen = false, free = 140 * mb))
        assertTrue(UpdateSpace.fits(45 * mb, onPen = true, free = 140 * mb))
    }

    @Test fun tamanhoDesconhecidoNaoBarra() {
        assertTrue(UpdateSpace.fits(0, onPen = false, free = 0))
    }

    @Test fun faltaDeEspacoSoTentaDeNovoComMaisEspaco() {
        assertTrue(UpdateSpace.retryAfterNoSpace(-1, 0, 45 * mb))                 // nunca falhou por espaço
        assertFalse(UpdateSpace.retryAfterNoSpace(200 * mb, 210 * mb, 45 * mb))   // disco quase igual: não baixa de novo
        assertTrue(UpdateSpace.retryAfterNoSpace(200 * mb, 485 * mb, 45 * mb))    // a Sala liberou 285 MB: destrava
    }

    @Test fun reconheceDiscoCheio() {
        val enospc = java.io.IOException("write failed: ENOSPC (No space left on device)")
        assertTrue(UpdateSpace.isNoSpace(enospc))
        assertTrue(UpdateSpace.isNoSpace(RuntimeException("x", enospc)))
        assertFalse(UpdateSpace.isNoSpace(java.io.IOException("HTTP 502")))
        assertFalse(UpdateSpace.isNoSpace(null))
    }
}
