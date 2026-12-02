package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quais processos pedem as preferências ao dono (revisão 02/12/2026: o :browser entrou junto com o :player). */
class CrossProcessPrefsProcessTest {
    @Test fun playerENavegadorPedemAoDono() {
        assertTrue(CrossProcessPrefs.remoteProcess("tv.sofaly.launcher:player"))
        assertTrue(CrossProcessPrefs.remoteProcess("tv.sofaly.launcher:browser"))
    }

    @Test fun principalEOutrosGuardamOArquivo() {
        assertFalse(CrossProcessPrefs.remoteProcess("tv.sofaly.launcher"))
        assertFalse(CrossProcessPrefs.remoteProcess("tv.sofaly.launcher:migration"))
        assertFalse(CrossProcessPrefs.remoteProcess(null))
    }
}
