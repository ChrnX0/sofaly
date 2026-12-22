package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.VisualCodigo
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * "Compartilhar visual" (22/12/2026): além do QR, o código de 12 letras para digitar na outra TV. O cartão inteiro (QR,
 * textos, código e botões) tem de caber nos 540 dp da tela, também nas línguas de texto comprido.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class VisualCodeCardTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    private fun todas(v: View): List<View> = listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { todas(v.getChildAt(it)) } else emptyList()

    private fun conferir(lingua: String) {
        RuntimeEnvironment.setQualifiers("$lingua-w960dp-h540dp-land-television-xhdpi")
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java, Intent(app, ConfigLauncherActivity::class.java)).setup()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val a = c.get()
        Class.forName("br.paulo.tvlauncher.settings.ConfigDialogsKt").getDeclaredMethod("mostrarQrVisual", ConfigLauncherActivity::class.java)
            .apply { isAccessible = true }.invoke(null, a)
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val d = ShadowDialog.getLatestDialog()
        val raiz = d.window!!.decorView
        val (w, h) = a.resources.displayMetrics.let { it.widthPixels to it.heightPixels }
        raiz.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        raiz.layout(0, 0, w, h)
        val vistas = todas(raiz)
        val codigo = vistas.filterIsInstance<TextView>().firstOrNull { a.getString(R.string.tvp_visual_codigo) in it.text }
        assertNotNull("$lingua: o código não aparece", codigo)
        val digitado = Regex("[0-9A-Z]{4}-[0-9A-Z]{4}-[0-9A-Z]{4}").find(codigo!!.text)!!.value
        assertNotNull("$lingua: a outra TV entende o código mostrado", VisualCodigo.decodificar(digitado))
        val botao = vistas.filterIsInstance<TextView>().first { it.text.toString() == a.getString(R.string.vq_fechar) }
        val qr = vistas.filterIsInstance<ImageView>().first()
        for ((nome, v) in listOf("QR" to qr, "código" to codigo, "Fechar" to botao)) {
            val p = IntArray(2).also { v.getLocationInWindow(it) }
            assertTrue("$lingua: $nome vai de ${p[1]} a ${p[1] + v.height} numa tela de $h", p[1] >= 0 && p[1] + v.height <= h)
        }
        val altura = (qr.parent as View).height
        assertTrue("$lingua: o cartão tem $altura px numa tela de $h", altura <= h)
        d.dismiss(); c.pause().stop().destroy()
    }

    @Test fun cartaoCabeEmPortugues() = conferir("pt")
    @Test fun cartaoCabeEmAlemao() = conferir("de")
    @Test fun cartaoCabeEmRusso() = conferir("ru")
    @Test fun cartaoCabeEmGrego() = conferir("el")
}
