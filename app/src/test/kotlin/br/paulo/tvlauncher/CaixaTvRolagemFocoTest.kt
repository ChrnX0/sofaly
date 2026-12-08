package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** Texto de diálogo maior que o teto de altura precisa ser alcançável pelo D-pad (rolagem focável); texto curto não. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class CaixaTvRolagemFocoTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun rolagem(msg: String): ScrollView {
        val d = CaixaTv(a).setMessage(msg).setPositiveButton("OK", null).create()
        d.show()
        val raiz = d.window!!.decorView as ViewGroup
        raiz.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        raiz.layout(0, 0, 1920, 1080)
        fun achar(v: View): ScrollView? = if (v is ScrollView) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { achar(g.getChildAt(it)) } }
        return achar(raiz)!!
    }

    @Test fun textoLongoRolaPeloDpad() = assertTrue(rolagem((1..200).joinToString("\n") { "linha $it" }).isFocusable)
    @Test fun textoCurtoNaoViraParadaDeFoco() = assertFalse(rolagem("curto").isFocusable)
}
