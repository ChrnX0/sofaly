package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Boot da Sala (08/12/2026): enquanto o onCreate do app roda, o serviço de teclas não conecta e a HOME do Google
 * fica na tela. Fixa que o que não desenha a 1ª tela sobe depois do 1º quadro da HOME, e que o Observador fica antes
 * (o FrameSpinWatch dele precisa ver a 1ª tela retomada).
 */
class BootAppLeveTest {
    private val fonte = CodeSource.file("LauncherApp.kt").readText()
    private val onCreate = fonte.substringAfter("override fun onCreate()").substringBefore("private fun ligarDepoisDaHome()")
    private val depois = fonte.substringAfter("private fun ligarDepoisDaHome()")

    private val adiados = listOf(
        "AudioSyncTv.watch(this)", "HeadphonesGuard.start(this)", "RemoteWatch.start(this)",
        "CompilarAot.iniciar(this)", "CobrancaPlay.atualizar(this)", "CompatibilidadeTv.vigiar(this)",
    )

    @Test fun oQueNaoDesenhaATelaEsperaOPrimeiroQuadro() {
        assertTrue(onCreate.contains("AfterFirstFrame.run(ADIAR_MS) { ligarDepoisDaHome() }"))
        for (c in adiados) {
            assertFalse("$c voltou ao onCreate", onCreate.contains(c))
            assertTrue("$c sumiu", depois.contains(c))
        }
    }

    @Test fun observadorFicaAntesDaHome() {
        assertTrue(onCreate.contains("ObserverTv.start(this)"))
        assertFalse(depois.contains("ObserverTv.start"))
    }
}
