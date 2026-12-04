package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.family.TravaHome
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import android.content.DialogInterface

/**
 * Pedir o PIN para mudar a organização da HOME (checklist 243): do menu do OK segurado ao PIN na caixa. A regra pura já
 * tem teste (IdeiasPesquisaTest); aqui vai o caminho de verdade com a caixa de PIN: chave desligada ou sem PIN não pede,
 * ligada pede e NÃO roda a ação, PIN errado recusa, PIN certo roda a ação e libera por 10 minutos. O menu real na HOME
 * da TV não foi verificado aqui.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class TravaHomeFluxoTest {
    private lateinit var controle: ActivityController<Activity>
    private lateinit var tela: Activity
    private var antes: TvNotice.Display? = null
    private val rapidos = ArrayList<String>()

    @Before fun prepara() {
        controle = Robolectric.buildActivity(Activity::class.java).setup()
        tela = controle.get()
        antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?) =
                TvNotice.Result.SHOWN
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) { rapidos += text }
        }
        PainelArmazem.definirPin(tela, "135790")
        Extras.definir(tela, Extras.Chave.PIN_HOME, true)
        liberadoAte(0L)
    }

    @After fun limpa() {
        TvNotice.display = antes
        Extras.definir(tela, Extras.Chave.PIN_HOME, false)
        liberadoAte(0L)
        controle.pause().stop().destroy()
        ShadowLooper.idleMainLooper()
    }

    private fun liberadoAte(v: Long) {
        TravaHome::class.java.getDeclaredField("liberadoAte").apply { isAccessible = true }.setLong(TravaHome, v)
    }

    private fun campo(v: View): EditText? {
        if (v is EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) campo(v.getChildAt(i))?.let { return it }
        return null
    }

    /** Digita [pin] na caixa aberta e aperta OK. */
    private fun digitar(pin: String) {
        val d = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue("a caixa de PIN devia estar aberta", d.isShowing)
        campo(d.window!!.decorView)!!.setText(pin)
        d.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
    }

    /** A conferência (PBKDF2) roda em fundo e volta à tela: espera até [pronto] (20 s, o CI é lento). */
    private fun esperar(pronto: () -> Boolean) {
        val ate = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < ate && !pronto()) { ShadowLooper.idleMainLooper(); Thread.sleep(20) }
        ShadowLooper.idleMainLooper()
    }

    @Test fun chaveDesligadaOuSemPinNaoPede() {
        Extras.definir(tela, Extras.Chave.PIN_HOME, false)
        assertFalse(TravaHome.precisaPin(tela))
        var rodou = false
        TravaHome.comPin(tela) { rodou = true }
        assertTrue("sem a chave a ação roda direto", rodou)
        assertEquals("e nenhuma caixa abriu", null, ShadowDialog.getLatestDialog())
        tela.getSharedPreferences("painel_seguro", Context.MODE_PRIVATE).edit().clear().commit()
        Extras.definir(tela, Extras.Chave.PIN_HOME, true)
        assertFalse(PainelArmazem.temPin(tela))
        assertFalse("ligada mas sem PIN definido: não trava", TravaHome.precisaPin(tela))
    }

    @Test fun ligadaPedeEnaoRodaAAcaoAteDigitar() {
        assertTrue(TravaHome.precisaPin(tela))
        var rodou = false
        TravaHome.comPin(tela) { rodou = true }
        assertFalse("a ação espera o PIN", rodou)
        assertTrue((ShadowDialog.getLatestDialog() as CaixaTv.Janela).isShowing)
    }

    @Test fun pinErradoRecusaENaoRoda() {
        var rodou = false
        TravaHome.comPin(tela) { rodou = true }
        digitar("111111")
        esperar { rapidos.isNotEmpty() }
        assertFalse(rodou)
        assertTrue(rapidos.contains(tela.getString(R.string.trava_home_errado)))
        assertTrue("continua travado", TravaHome.precisaPin(tela))
    }

    @Test fun pinCertoRodaELiberaPorDezMinutos() {
        var rodou = false
        TravaHome.comPin(tela) { rodou = true }
        digitar("135790")
        esperar { rodou }
        assertTrue("PIN certo roda a ação", rodou)
        assertFalse("liberado por 10 minutos", TravaHome.precisaPin(tela))
        var segunda = false
        TravaHome.comPin(tela) { segunda = true }
        assertTrue("dentro dos 10 minutos não pede de novo", segunda)
    }
}
