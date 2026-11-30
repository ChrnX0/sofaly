package br.paulo.tvlauncher

import br.paulo.tvlauncher.ExternalStoreRules.Candidato
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExternalStoreRulesTest {
    private val gb = 1024L * 1024 * 1024
    private val interno = Candidato("/storage/emulated/0/Android/data/x/files", removivel = false, montado = true, livre = 2 * gb)

    @Test fun semPenDriveFicaNoInterno() = assertNull(ExternalStoreRules.melhor(listOf(interno)))

    @Test fun penDriveMontadoComEspacoGanha() {
        val pen = Candidato("/storage/8991-1F25/Android/data/x/files", removivel = true, montado = true, livre = 28 * gb)
        assertEquals(pen, ExternalStoreRules.melhor(listOf(interno, pen)))
    }

    @Test fun penDriveCheioOuDesmontadoNaoServe() {
        val cheio = Candidato("/storage/A/x", removivel = true, montado = true, livre = ExternalStoreRules.MIN_LIVRE - 1)
        val fora = Candidato("/storage/B/x", removivel = true, montado = false, livre = 28 * gb)
        assertNull(ExternalStoreRules.melhor(listOf(interno, cheio, fora)))
    }

    @Test fun doisPenDrivesVaiNoDeMaisEspaco() {
        val a = Candidato("/storage/A/x", removivel = true, montado = true, livre = 4 * gb)
        val b = Candidato("/storage/B/x", removivel = true, montado = true, livre = 9 * gb)
        assertEquals(b, ExternalStoreRules.melhor(listOf(a, b)))
    }
}
