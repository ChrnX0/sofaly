package br.paulo.tvlauncher.family

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.accessibility.AccessibilityEvent
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.util.Calendar

/**
 * Tempo de tela por dia (checklist 264/548, 04/12/2026), de ponta a ponta sem TV: o serviço de acessibilidade avisa
 * que uma janela abriu ([TempoTelaTv.janela]) e, com a cota de hoje gasta, o app da frente volta para a HOME com o
 * aviso "acabou". As regras puras (conta do dia, hora manual) já têm teste; aqui é o caminho que a TV percorre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class TempoTelaFluxoTest {
    /** Um serviço de acessibilidade qualquer: o Robolectric anota as ações globais (HOME) que ele faz. */
    class Servico : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val avisos = mutableListOf<String>()

    @Before fun prepara() {
        AppContext.app = RuntimeEnvironment.getApplication()
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += "$title|$text"; return TvNotice.Result.SHOWN
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
    }

    @After fun limpa() {
        TvNotice.display = null
        Extras.prefs(ctx).edit().clear().commit()
    }

    private fun hoje(): Int = Calendar.getInstance().let { it.get(Calendar.YEAR) * 10000 + (it.get(Calendar.MONTH) + 1) * 100 + it.get(Calendar.DAY_OF_MONTH) }

    /** Gasta [minutos] da cota de hoje (cota de 30 min). */
    private fun usado(minutos: Int) {
        TempoTelaTv.definirCota(ctx, 30)
        Extras.definirTexto(ctx, TempoTela.CHAVE_ESTADO, TempoTela.escrever(TempoTela.Estado(hoje(), minutos * 60_000L, 0)))
    }

    private fun janelaCom(pacote: String, classe: String? = null): List<String> {
        val s = Robolectric.setupService(Servico::class.java)
        ViewingFront.set(pacote, classe)
        TempoTelaTv.janela(s)
        assertEquals("a HOME do sistema é a do Google", emptyList<Int>(), shadowOf(s).globalActionsPerformed)
        return generateSequence { shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity }
            .mapNotNull { it.component?.className }.toList()
    }

    private fun chave(ligada: Boolean) = Extras.prefs(ctx).edit().putBoolean(Extras.Chave.TEMPO_TELA.name, ligada).commit()

    @Test fun desligadaDeFabricaNaoFechaNada() {
        assertEquals(false, Extras.ligado(ctx, Extras.Chave.TEMPO_TELA))
        usado(45)
        assertEquals(emptyList<String>(), janelaCom("com.netflix.ninja"))
        assertEquals(emptyList<String>(), avisos)
    }

    @Test fun cotaGastaFechaOAppDaFrenteEAvisa() {
        chave(true); usado(30)
        // O aviso sai no máximo a cada 10 s (elapsedRealtime). Na TV o relógio já passou disso; o do Robolectric começa em 0,1 s.
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(11))
        assertEquals(listOf(TvScreens.className(TvScreens.MAIN)), janelaCom("com.netflix.ninja"))
        assertEquals(1, avisos.size)
        assertTrue(avisos[0], avisos[0].startsWith(ctx.getString(br.paulo.tvlauncher.resources.R.string.tela_titulo) + "|"))
        assertTrue(avisos[0], avisos[0].endsWith("|" + ctx.getString(br.paulo.tvlauncher.resources.R.string.tela_acabou)))
    }

    @Test fun comTempoSobrandoNaoFecha() {
        chave(true); usado(10)
        assertEquals(emptyList<String>(), janelaCom("com.netflix.ninja"))
        assertEquals(TempoTelaTv.restanteMs(ctx), 20 * 60_000L)
    }

    @Test fun aHomeEOsAppsLiberadosNaoFecham() {
        chave(true); usado(30)
        Extras.definirTexto(ctx, HoraDormir.CHAVE_PERMITIDOS, "com.google.android.youtube.tvkids")
        assertEquals("app liberado pelos pais", emptyList<String>(), janelaCom("com.google.android.youtube.tvkids"))
        assertEquals("a nossa HOME", emptyList<String>(), janelaCom(ctx.packageName, "br.paulo.tvlauncher.MainActivity"))
        assertEquals("as Configurações da TV", emptyList<String>(), janelaCom("com.android.tv.settings"))
    }

    @Test fun maisTrintaMinutosReabremODia() {
        chave(true); usado(30)
        TempoTelaTv.darMais(ctx)
        assertEquals(30 * 60_000L, TempoTelaTv.restanteMs(ctx))
        assertEquals(emptyList<String>(), janelaCom("com.netflix.ninja"))
    }

    @Test fun ontemNaoContaHoje() {
        chave(true)
        TempoTelaTv.definirCota(ctx, 30)
        Extras.definirTexto(ctx, TempoTela.CHAVE_ESTADO, TempoTela.escrever(TempoTela.Estado(20000101, 99 * 60_000L, 0)))
        assertEquals(emptyList<String>(), janelaCom("com.netflix.ninja"))
        assertEquals(30 * 60_000L, TempoTelaTv.restanteMs(ctx))
    }
}
