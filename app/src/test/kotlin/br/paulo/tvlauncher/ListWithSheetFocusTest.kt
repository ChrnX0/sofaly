package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Com um painel aberto (camada), o D-pad não pode escapar para a coluna escurecida atrás dele. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class ListWithSheetFocusTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()

    @Test fun colunaNaoOferecefocoEnquantoOPainelEstaAberto() {
        val vazio = object : BaseAdapter() {
            override fun getCount() = 0
            override fun getItem(p: Int) = p
            override fun getItemId(p: Int) = p.toLong()
            override fun getView(p: Int, v: View?, g: ViewGroup): View = View(a)
        }
        val q = ListWithSheet(a, "Teste", vazio, {}) {}
        assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, q.coluna.descendantFocusability)
        q.camada.visibility = View.VISIBLE
        assertEquals(ViewGroup.FOCUS_BLOCK_DESCENDANTS, q.coluna.descendantFocusability)
        q.fecharPainel()
        assertEquals(ViewGroup.FOCUS_BEFORE_DESCENDANTS, q.coluna.descendantFocusability)
    }
}
