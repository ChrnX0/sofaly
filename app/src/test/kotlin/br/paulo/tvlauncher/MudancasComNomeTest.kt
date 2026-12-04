package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.settings.nomeDaLinha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/**
 * "Mudanças recentes" dizia só "Configurações, Ajuste" (Revisão, 04/12/2026): o passo agora leva o nome da linha com o
 * foco ("Configurações › Tema"), e a lista abre com o foco na mudança mais nova, não na rolagem sem nome.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class MudancasComNomeTest {
    @Test fun nomeEhOPrimeiroTextoVisivelDaLinha() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val linha = LinearLayout(a).apply {
            addView(TextView(a).apply { text = "escondido"; visibility = View.GONE })
            addView(LinearLayout(a).apply {
                addView(TextView(a).apply { text = "  Tema\n do app " })
                addView(TextView(a).apply { text = "Escuro" })
            })
        }
        assertEquals("Tema do app", nomeDaLinha(linha))
        assertNull(nomeDaLinha(null))
        assertNull(nomeDaLinha(LinearLayout(a)))
        assertEquals(60, nomeDaLinha(TextView(a).apply { text = "x".repeat(200) })!!.length)
    }

    @Test fun vigiaUsaONomeEATelaFocaAPrimeira() {
        val f = CodeSource.file("Desfazer.kt").readText()
        assertTrue("o passo leva o nome da linha", f.contains("nomeDaLinha(activity.currentFocus)") && f.contains("\"\$rotulo › \$qual\""))
        assertTrue("a rolagem não pega o foco", f.contains("isFocusable = false; addView(coluna)"))
        assertTrue("o foco começa na mais nova", f.contains("primeira.requestFocus()"))
    }
}
