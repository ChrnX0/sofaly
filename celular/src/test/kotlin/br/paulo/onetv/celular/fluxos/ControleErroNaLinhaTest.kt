package br.paulo.onetv.celular.fluxos

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.R
import br.paulo.onetv.celular.Tvs
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Caça 09/12/2026 (lote 3): o aviso de erro do Controle ("recusou", "sem TV", "entre no painel") ficava na tela até a
 * próxima tecla, mesmo com a pergunta de 2 s já vendo a TV de volta e logada. NÃO cobre o desenho nem a TV de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class ControleErroNaLinhaTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private fun s(id: Int) = app.getString(id)
    private var tvFalsa: TvFalsa? = null

    @Before fun preparar() { FakeKeystore.install() }
    @After fun parar() { TvFalsa.drenar(); tvFalsa?.parar() }

    private fun todas(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { todas(v.getChildAt(it)) } else emptyList()
    private fun tem(a: Activity, t: String) = todas(a.window.decorView).any { it is TextView && it.text.toString() == t }

    @Test fun erroDaTeclaSomeQuandoAPerguntaVeAtvDeVoltaELogada() {
        val f = TvFalsa().also { tvFalsa = it }
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala"}""")
        f.responder("/api/tela/tecla", """{"erro":"x"}""", 500)
        val tv = Pareamento.Tv("Sala", "127.0.0.1", f.fp, "", "aaaa0002", "").also { Tvs.guardar(app, it) }
        val c = Robolectric.buildActivity(ControleActivity::class.java,
            Intent(app, ControleActivity::class.java).putExtra(ControleActivity.EXTRA_CHAVE, Pareamento.chave(tv))).setup().get()
        val area = todas(c.window.decorView).first { it.contentDescription?.toString() == s(R.string.cel_ctrl_area) }
        assertTrue(area.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertTrue("o erro não apareceu", TvFalsa.esperar(10_000) { tem(c, s(R.string.cel_ctrl_recusou)) })
        // A TV segue respondendo ao estado (logada): a próxima pergunta apaga o erro.
        assertTrue("o erro ficou na tela", TvFalsa.esperar(15_000) {
            ShadowLooper.idleMainLooper(2100, TimeUnit.MILLISECONDS); !tem(c, s(R.string.cel_ctrl_recusou))
        })
    }
}
