package br.paulo.tvlauncher.telas

import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ExtrasActivity
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.family.PinCounter
import br.paulo.tvlauncher.family.TempoTela
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.Calendar
import java.util.concurrent.TimeUnit

/** Extras › Hora de dormir › "Dar mais 30 minutos hoje" (24/12/2026): só com o PIN, e a coluna da direita diz a hora nova. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class HoraDormirMaisTempoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pin = "482913"
    private var tela: ActivityController<ExtrasActivity>? = null

    @Before fun prepara() {
        AppContext.app = app
        val t = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 24, 20, 57, 0) }.timeInMillis
        HoraDormirTv.relogio = { t }
        Extras.prefs(app).edit().putBoolean(Extras.Chave.HORA_DORMIR.name, true).commit()
        PainelArmazem.definirPin(app, pin)
    }

    @After fun limpa() {
        ShadowDialog.getLatestDialog()?.dismiss()
        tela?.pause()?.stop()?.destroy()
        HoraDormirTv.relogio = System::currentTimeMillis
        Extras.prefs(app).edit().clear().commit()
        app.getSharedPreferences(Prefs.CONFIG_PIN, 0).edit().clear().commit()
        app.getSharedPreferences("painel_seguro", 0).edit().clear().commit()
    }

    private fun textos(v: View): List<TextView> =
        (if (v is TextView) listOf(v) else emptyList()) + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { textos(g.getChildAt(it)) } } ?: emptyList())

    private fun abrir(): ExtrasActivity = Robolectric.buildActivity(ExtrasActivity::class.java,
        android.content.Intent().putExtra(ExtrasActivity.EXTRA_FOCO, app.getString(R.string.dormir_titulo))).setup().also { tela = it }.get()

    /** Aperta a linha: a mesma frase existe também no tempo de tela; a da hora de dormir vem antes. */
    private fun apertar(a: ExtrasActivity) {
        var v: View = textos(a.window.decorView).first { it.text.toString() == app.getString(R.string.tela_mais, TempoTela.EXTRA_MIN) }
        while (!v.hasOnClickListeners()) v = v.parent as View
        v.performClick()
        ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
    }

    private fun digitar(texto: String) {
        val caixa = ShadowDialog.getLatestDialog()
        assertTrue("pediu o PIN", caixa != null && caixa.isShowing)
        val campo = textos(caixa.window!!.decorView).filterIsInstance<EditText>().first()
        campo.setText(texto); campo.onEditorAction(EditorInfo.IME_ACTION_DONE)
    }

    private fun esperar(pronto: () -> Boolean) {
        val fim = System.nanoTime() + 10_000_000_000L
        while (!pronto() && System.nanoTime() < fim) { Thread.sleep(20); ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS) }
    }

    @Test fun oPinCertoLiberaEATelaDizAteQuando() {
        val a = abrir(); apertar(a)
        assertNull("só depois do PIN", HoraDormirTv.liberadoAte(app))
        digitar(pin)
        esperar { HoraDormirTv.liberadoAte(app) != null }
        assertNotNull(HoraDormirTv.liberadoAte(app))
        val hora = app.getString(R.string.col_sleep_at, TimeText.minuteOfDay(21 * 60 + 30))
        esperar { textos(a.window.decorView).any { it.text.toString() == hora } }
        assertTrue("coluna da direita", textos(a.window.decorView).any { it.text.toString() == hora })
    }

    @Test fun oPinErradoNaoLibera() {
        val a = abrir(); apertar(a); digitar("111111")
        // O erro fica contado quando a conferência, em segundo plano, termina: só aí dá para dizer que não liberou.
        esperar { PinCounter.read(app, Prefs.CONFIG_PIN).erros > 0 }
        assertTrue("contou o erro", PinCounter.read(app, Prefs.CONFIG_PIN).erros > 0)
        ShadowLooper.idleMainLooper(20, TimeUnit.MILLISECONDS)
        assertNull(HoraDormirTv.liberadoAte(app))
    }

    @Test fun comAChaveDesligadaNaoGuardaNada() {
        Extras.prefs(app).edit().putBoolean(Extras.Chave.HORA_DORMIR.name, false).commit()
        apertar(abrir())
        assertNull(HoraDormirTv.liberadoAte(app))
    }
}
