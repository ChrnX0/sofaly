package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Itens 107 (aviso de acessibilidade) e 109 (HOME do modo de segurança), provados sem TV (04/12/2026): o comportamento
 * dos botões e do BACK, que as fotos das telas não conferem. Não verifica o desenho na TV (isso é o olhar final).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AvisoESegurancaTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun achar(v: View, texto: String): View? {
        if (v is TextView && v.text.toString().contains(texto)) {
            var p: View? = v
            while (p != null && !p.hasOnClickListeners()) p = p.parent as? View
            return p ?: v
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) achar(v.getChildAt(i), texto)?.let { return it }
        return null
    }

    private fun raiz(a: Activity) = a.window.decorView

    @Test fun avisoComecaEmAgoraNaoEFechaSemAbrirNada() {
        val a = Robolectric.buildActivity(AcessibilidadeAvisoActivity::class.java).setup().get()
        val agoraNao = achar(raiz(a), app.getString(R.string.acc_aviso_nao))
        assertNotNull(agoraNao)
        assertTrue("o foco começa em Agora não: ninguém concorda sem querer", agoraNao!!.isFocused)
        agoraNao.performClick()
        assertTrue(a.isFinishing)
        assertNull("Agora não não abre as configurações", shadowOf(a).nextStartedActivity)
    }

    @Test fun avisoConcordoAbreAcessibilidadeEFecha() {
        val a = Robolectric.buildActivity(AcessibilidadeAvisoActivity::class.java).setup().get()
        val concordo = achar(raiz(a), app.getString(R.string.acc_aviso_sim))
        assertNotNull(concordo)
        assertFalse("Concordo não é o foco inicial", concordo!!.isFocused)
        concordo.performClick()
        val i = shadowOf(a).nextStartedActivity
        assertNotNull(i)
        assertTrue(i.action.toString(), i.action!!.contains("ACCESSIBILITY"))
        assertTrue(a.isFinishing)
    }

    @Test fun avisoMostraOCaminhoEmTexto() {
        val a = Robolectric.buildActivity(AcessibilidadeAvisoActivity::class.java).setup().get()
        assertNotNull(achar(raiz(a), app.getString(R.string.acc_aviso_onde, app.getString(R.string.lbl_teclas)).take(20)))
    }

    @Test fun homeSeguraComModoLigadoFicaEBackNaoSai() {
        ModoSeguro.ligarParaTeste(app)
        assertTrue(ModoSeguro.ativo(app))
        val a = Robolectric.buildActivity(HomeSeguraActivity::class.java).setup().get()
        assertFalse("modo ligado: a tela fica", a.isFinishing)
        @Suppress("DEPRECATION") a.onBackPressed()
        assertFalse("BACK não sai: esta tela É a tela inicial", a.isFinishing)
        assertNotNull(achar(raiz(a), app.getString(R.string.seg_procurar)))
        ModoSeguro.sair(app)
    }

    @Test fun homeSeguraTentarANormalSaiDoModoEAbreAHome() {
        ModoSeguro.ligarParaTeste(app)
        val a = Robolectric.buildActivity(HomeSeguraActivity::class.java).setup().get()
        achar(raiz(a), app.getString(R.string.seg_normal))!!.performClick()
        assertFalse("sair zera o modo", ModoSeguro.ativo(app))
        val i = shadowOf(a).nextStartedActivity
        assertNotNull(i)
        assertEquals(TvScreens.intent(app, TvScreens.MAIN).component, i.component)
        assertTrue(a.isFinishing)
    }

    @Test fun homeSeguraSemModoVoltaParaAHomeNormalAoRetomar() {
        ModoSeguro.sair(app)
        val a = Robolectric.buildActivity(HomeSeguraActivity::class.java).setup().get()
        assertTrue("versão nova chegou ou saiu pelo adb: volta à HOME", a.isFinishing)
        assertEquals(TvScreens.intent(app, TvScreens.MAIN).component, shadowOf(a).nextStartedActivity.component)
    }
}
