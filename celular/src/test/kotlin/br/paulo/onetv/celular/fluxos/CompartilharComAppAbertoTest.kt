package br.paulo.onetv.celular.fluxos

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Caça 10/12/2026: "Compartilhar" com o app já aberto na lista chega em onNewIntent (singleTop); era descartado. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class CompartilharComAppAbertoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun textos(v: View, saida: MutableList<String>) {
        if (v is TextView) saida += v.text.toString()
        if (v is ViewGroup) for (i in 0 until v.childCount) textos(v.getChildAt(i), saida)
    }

    @Test fun compartilharComAListaAbertaTrocaOTitulo() {
        Tvs.guardar(app, Pareamento.Tv("Sala", "192.168.1.50", "", "", "aaaa0001", ""))
        Tvs.guardar(app, Pareamento.Tv("Quarto", "192.168.1.51", "", "", "aaaa0002", ""))
        val c = Robolectric.buildActivity(TvsActivity::class.java, Intent(Intent.ACTION_MAIN)).setup()
        val antes = mutableListOf<String>().also { textos(c.get().window.decorView, it) }
        assertTrue(antes.contains(app.getString(R.string.cel_titulo)))
        c.newIntent(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://exemplo.org"))
        val depois = mutableListOf<String>().also { textos(c.get().window.decorView, it) }
        assertEquals(true, depois.contains(app.getString(R.string.cel_mandar_para)))
    }
}
