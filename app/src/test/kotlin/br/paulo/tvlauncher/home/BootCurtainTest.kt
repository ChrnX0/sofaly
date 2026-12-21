package br.paulo.tvlauncher.home

import android.graphics.PixelFormat
import android.view.WindowManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowSettings

/**
 * A cortina do boot (BootCurtain) fica por cima da HOME do Google enquanto a nossa monta. Ela não pode roubar as teclas
 * (sem foco: o controle segue para quem está embaixo) nem animar a entrada (apareceria tarde), e sem a permissão de
 * sobreposição não faz nada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class BootCurtainTest {

    @Test fun janelaSemFocoSemToqueOpacaPorCimaSemAnimacao() {
        val p = BootCurtain.params()
        assertEquals(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, p.type)
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, p.width)
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, p.height)
        assertEquals(PixelFormat.OPAQUE, p.format)
        assertEquals(0, p.windowAnimations)
    }

    @Test fun semPermissaoDeSobreposicaoNaoPoeNadaEAThreadTermina() {
        ShadowSettings.setCanDrawOverlays(false)
        BootCurtain.show(RuntimeEnvironment.getApplication())
        // A decisão roda na thread da cortina (começa no attachBaseContext); sem permissão ela sai sem janela.
        val fim = System.currentTimeMillis() + 3_000
        while ("cortina-boot" in nomes() && System.currentTimeMillis() < fim) Thread.sleep(20)
        assertTrue("a thread da cortina deveria terminar: ${nomes()}", "cortina-boot" !in nomes())
        BootCurtain.cancel()   // desistência depois do fim: não quebra
    }

    private fun nomes() = Thread.getAllStackTraces().keys.map { it.name }

    @Test fun teto() {
        assertTrue(BootCurtain.TETO_MS in 8_000L..15_000L)
        assertTrue(BootCurtain.FOLGA_MS in 300L..1_500L)
    }

    /** Reboots da Sala (08/12): a thread disputava a CPU do boot e chegou 0,3 s depois do Google numa das 3 vezes. */
    @Test fun threadComPrioridadeDeDesenho() {
        assertEquals(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY, BootCurtain.PRIORIDADE)
    }

    /**
     * Reboot da v491867 (08/12): o 1º quadro acelerado da cortina levou 0,55 s (RenderThread e EGL no boot). A vista usa
     * um contexto sem FLAG_HARDWARE_ACCELERATED, que o WindowManagerGlobal.addView lê para ligar a aceleração; o app segue igual.
     */
    @Test fun vistaDesenhaEmSoftwareSemMexerNoApp() {
        val app = RuntimeEnvironment.getApplication()
        app.applicationInfo.flags = app.applicationInfo.flags or android.content.pm.ApplicationInfo.FLAG_HARDWARE_ACCELERATED
        val c = BootCurtain.semAceleracao(app)
        assertEquals(0, c.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_HARDWARE_ACCELERATED)
        assertTrue(app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_HARDWARE_ACCELERATED != 0)
        assertEquals(app.packageName, c.packageName)
        // A vista criada com ele enxerga a cópia (é o view.getContext() que o addView consulta).
        assertEquals(0, android.view.View(c).context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_HARDWARE_ACCELERATED)
    }
}
