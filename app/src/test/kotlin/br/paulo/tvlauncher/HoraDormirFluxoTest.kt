package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.media.AudioManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import br.paulo.tvlauncher.alarm.HoraDormir
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Hora de dormir (checklist 547, 04/12/2026), de ponta a ponta sem TV: o serviço de acessibilidade avisa a janela que
 * abriu ([HoraDormirTv.janela]) e a tecla de volume ([HoraDormirTv.tecla]). Dentro do horário, app fora da lista volta
 * para a HOME com o aviso; o permitido, os essenciais e o teclado da TV ficam; o volume não passa do teto. As regras
 * puras (horário por dia, teto só valendo dentro dele) já têm teste em ArmazenamentoAlarmesChecklistTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class HoraDormirFluxoTest {
    class Servico : AccessibilityService() {
        override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private val avisos = mutableListOf<String>()
    private val am get() = ctx.getSystemService(AudioManager::class.java)

    @Before fun prepara() {
        AppContext.app = RuntimeEnvironment.getApplication()
        // O aviso sai no máximo a cada 10 s: zera o último (o objeto vive entre os testes).
        HoraDormirTv::class.java.getDeclaredField("ultimoAviso").apply { isAccessible = true }.setLong(HoraDormirTv, 0L)
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(11))
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?): TvNotice.Result {
                avisos += title; return TvNotice.Result.SHOWN
            }
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) {}
        }
    }

    @After fun limpa() {
        TvNotice.display = null
        Extras.prefs(ctx).edit().clear().commit()
    }

    /** Uma janela de 1 h em volta de agora nos 7 dias: o teste não depende da hora em que roda. */
    private fun agoraEHoraDeDormir() {
        val c = java.util.Calendar.getInstance()
        val agora = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        HoraDormirTv.definirDias(ctx, List(7) { HoraDormir.Janela(Math.floorMod(agora - 30, 1440), Math.floorMod(agora + 30, 1440)) })
        Extras.definir(ctx, Extras.Chave.HORA_DORMIR, true)
    }

    private fun janela(pacote: String, classe: String? = null): List<String> {
        val s = Robolectric.setupService(Servico::class.java)
        HoraDormirTv.janela(s, pacote, classe)
        assertEquals("a HOME do sistema é a do Google", emptyList<Int>(), shadowOf(s).globalActionsPerformed)
        return generateSequence { shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity }
            .mapNotNull { it.component?.className }.toList()
    }

    private val casa = listOf(TvScreens.className(TvScreens.MAIN))
    private val nada = emptyList<String>()

    @Test fun desligadaDeFabricaNaoFechaNada() {
        assertFalse(Extras.ligado(ctx, Extras.Chave.HORA_DORMIR))
        assertEquals(nada, janela("com.netflix.ninja"))
        assertEquals(emptyList<String>(), avisos)
    }

    @Test fun noHorarioAppForaDaListaVoltaParaAHomeComAviso() {
        agoraEHoraDeDormir()
        assertEquals(casa, janela("com.netflix.ninja"))
        assertEquals(listOf(ctx.getString(br.paulo.tvlauncher.resources.R.string.dormir_titulo)), avisos)
        // Insistir logo em seguida fecha de novo, mas sem outro aviso (no máximo 1 a cada 10 s).
        assertEquals(casa, janela("com.netflix.ninja"))
        assertEquals(1, avisos.size)
    }

    @Test fun nossoPlayerFechaAHomeEOsAjustesNao() {
        agoraEHoraDeDormir()
        assertEquals(casa, janela(ctx.packageName, AppIdentity.className("PlayerActivity")))
        assertEquals(nada, janela(ctx.packageName, AppIdentity.className("MainActivity")))
        assertEquals(nada, janela("com.android.tv.settings"))
        assertEquals(nada, janela("com.google.android.apps.tv.launcherx"))
    }

    @Test fun appDaListaDosPaisEOTecladoDaTvFicam() {
        agoraEHoraDeDormir()
        Extras.definirTexto(ctx, HoraDormir.CHAVE_PERMITIDOS, "com.spotify.tv.android, br.com.historinhas")
        assertEquals(nada, janela("br.com.historinhas"))
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD, "com.teclado.grande/.Ime")
        assertEquals("o teclado escolhido na TV aparece por cima do app liberado", nada, janela("com.teclado.grande"))
        assertEquals(casa, janela("com.netflix.ninja"))
    }

    @Test fun volumeNaoPassaDoTetoEDesceSeJaPassou() {
        agoraEHoraDeDormir()
        Extras.definirNumero(ctx, HoraDormir.CHAVE_TETO, 30)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val limite = max * 30 / 100
        val subir = KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, limite - 1, 0)
        assertFalse("abaixo do teto, VOLUME + passa", HoraDormirTv.tecla(ctx, subir))
        am.setStreamVolume(AudioManager.STREAM_MUSIC, limite, 0)
        assertTrue("no teto, VOLUME + é engolido", HoraDormirTv.tecla(ctx, subir))
        assertEquals(limite, am.getStreamVolume(AudioManager.STREAM_MUSIC))
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max, 0)   // alguém subiu antes do horário
        assertTrue(HoraDormirTv.tecla(ctx, subir))
        assertEquals("desce até o teto", limite, am.getStreamVolume(AudioManager.STREAM_MUSIC))
        assertFalse("VOLUME − sempre passa", HoraDormirTv.tecla(ctx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_DOWN)))
    }

    @Test fun foraDaHoraDeDormirOVolumeELivre() {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, max - 1, 0)
        assertFalse(HoraDormirTv.tecla(ctx, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)))
        assertEquals(max - 1, am.getStreamVolume(AudioManager.STREAM_MUSIC))
    }
}
