package br.paulo.tvlauncher

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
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
 * Item 94 (Vindo do Projectivy), provado sem TV (04/12/2026): a tela só aparece UMA vez e só com o Projectivy instalado;
 * "Pronto" fecha; o passo da acessibilidade passa pelo aviso proeminente. Não verifica o desenho na TV.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class VindoDoProjectivyFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    private fun instalarProjectivy() {
        val ai = ApplicationInfo().apply { packageName = VindoDoProjectivyActivity.PACOTE }
        shadowOf(app.packageManager).installPackage(PackageInfo().apply { packageName = VindoDoProjectivyActivity.PACOTE; applicationInfo = ai })
    }

    @Test fun semProjectivyNaoAbreENaoGastaAVez() {
        assertFalse(VindoDoProjectivyActivity.instalado(app))
        val home = Robolectric.buildActivity(android.app.Activity::class.java).create().get()
        VindoDoProjectivyActivity.talvezMostrar(home)
        assertNull(shadowOf(home).nextStartedActivity)
        // a chave de "visto" fica marcada: se o Projectivy chegar depois, a tela de boas-vindas dele não reaparece sozinha
        instalarProjectivy()
        VindoDoProjectivyActivity.talvezMostrar(home)
        assertNull("já foi marcada como vista", shadowOf(home).nextStartedActivity)
    }

    @Test fun comProjectivyAbreUmaVezSo() {
        instalarProjectivy()
        assertTrue(VindoDoProjectivyActivity.instalado(app))
        val home = Robolectric.buildActivity(android.app.Activity::class.java).create().get()   // a HOME chama com a própria Activity
        VindoDoProjectivyActivity.talvezMostrar(home)
        val i = shadowOf(home).nextStartedActivity
        assertNotNull(i)
        assertEquals(VindoDoProjectivyActivity::class.java.name, i.component!!.className)
        VindoDoProjectivyActivity.talvezMostrar(home)
        assertNull("na 2ª volta à HOME não abre de novo", shadowOf(home).nextStartedActivity)
    }

    @Test fun passoDaAcessibilidadeAbreOAvisoEProntoFecha() {
        val a = Robolectric.buildActivity(VindoDoProjectivyActivity::class.java).setup().get()
        fun achar(v: android.view.View, t: String): android.view.View? {
            if (v is android.widget.TextView && v.text.toString().contains(t)) {
                var p: android.view.View? = v
                while (p != null && !p.hasOnClickListeners()) p = p.parent as? android.view.View
                return p
            }
            if (v is android.view.ViewGroup) for (k in 0 until v.childCount) achar(v.getChildAt(k), t)?.let { return it }
            return null
        }
        achar(a.window.decorView, app.getString(R.string.vp_4))!!.performClick()
        val i = shadowOf(a).nextStartedActivity
        assertEquals(AcessibilidadeAvisoActivity::class.java.name, i.component!!.className)
        assertFalse("abrir o aviso não fecha a migração", a.isFinishing)
        achar(a.window.decorView, app.getString(R.string.vp_pronto))!!.performClick()
        assertTrue(a.isFinishing)
    }
}
