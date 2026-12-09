package br.paulo.tvlauncher

import android.content.DialogInterface
import android.content.Intent
import android.provider.AlarmClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper

/**
 * Timer de app desconhecido (09/12/2026): o SET_TIMER de um chamador que não é de confiança (ou que o Android não
 * informa) não marca nada até a pessoa apertar "Marcar"; Cancelar e Voltar não marcam. Igual ao alarme
 * (AlarmesActivity.tratarPedido). Aqui o chamador é desconhecido: no Robolectric a Activity não tem "launchedFromPackage".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TimerConfirmaTest {
    private fun pedido(segundos: Int) = Intent(Intent.ACTION_MAIN).setAction(AlarmClock.ACTION_SET_TIMER)
        .putExtra(AlarmClock.EXTRA_LENGTH, segundos).putExtra(AlarmClock.EXTRA_MESSAGE, "Massa")

    private fun abrir(segundos: Int) = Robolectric.buildActivity(TimerActivity::class.java, pedido(segundos)).setup()

    @Test fun appDesconhecidoNaoMarcaAntesDeConfirmar() {
        val app = RuntimeEnvironment.getApplication()
        val c = abrir(600)
        ShadowLooper.idleMainLooper()
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue("a confirmação aparece", d.isShowing)
        assertNull("nada marcado antes do OK", Timer.ativo(app))
        assertFalse("a tela espera a resposta", c.get().isFinishing)
    }

    @Test fun marcarConfirmaEMarcaOTimerPedido() {
        val app = RuntimeEnvironment.getApplication()
        val c = abrir(600)
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        d.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        ShadowLooper.idleMainLooper()
        val t = Timer.ativo(app)
        assertNotNull("marcou depois do OK", t)
        assertEquals("Massa", t!!.nome)
        assertTrue(c.get().isFinishing)
    }

    @Test fun cancelarNaoMarcaNada() {
        val app = RuntimeEnvironment.getApplication()
        val c = abrir(600)
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        d.getButton(DialogInterface.BUTTON_NEGATIVE)!!.performClick()
        ShadowLooper.idleMainLooper()
        assertNull(Timer.ativo(app))
        assertTrue(c.get().isFinishing)
    }

    @Test fun listaDeConfiancaTemAssistenteSistemaEMenuDeApps() {
        assertTrue(AlarmesActivity.CONFIAVEIS.containsAll(listOf(
            "com.google.android.katniss", "com.google.android.googlequicksearchbox", "android",
            "com.google.android.apps.tv.launcherx")))
    }
}
