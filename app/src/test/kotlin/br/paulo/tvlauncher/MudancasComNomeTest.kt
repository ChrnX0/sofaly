package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.settings.Desfazer
import br.paulo.tvlauncher.settings.VigiaDesfazer
import br.paulo.tvlauncher.settings.nomeDaLinha
import android.content.Context
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit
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
        assertTrue("o passo leva o nome da linha", f.contains("nomeDaLinha(focoAgora())") && f.contains("activity.currentFocus ?:") && f.contains("\"\$rotulo › \$qual\""))
        assertTrue("a rolagem não pega o foco", f.contains("isFocusable = false; addView(coluna)"))
        assertTrue("o foco começa na mais nova", f.contains("primeira.requestFocus()"))
    }

    /**
     * Revisão, Sala 04/12/2026 (v485908): alternar "Logo ao ligar a TV" e subir com o foco antes do registro anotou o nome da
     * linha de cima ("Devolver a tela inicial ao Google"). O nome é o da linha com o foco quando a mudança chegou.
     */
    @Test fun nomeEhODaLinhaQueMudouMesmoComOFocoJaEmOutra() {
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val c = Robolectric.buildActivity(Activity::class.java).create()
        val a = c.get()
        fun linha(t: String) = LinearLayout(a).apply { isFocusable = true; addView(TextView(a).apply { text = t }) }
        val cima = linha("Devolver a tela inicial ao Google")
        val logo = linha("Logo ao ligar a TV")
        a.setContentView(LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; addView(cima); addView(logo) })
        VigiaDesfazer.ligar(a, "Configurações", mostrarBarra = false)
        c.start().resume().visible()
        assertTrue(logo.requestFocus())
        a.getSharedPreferences("launcher", Context.MODE_PRIVATE).edit().putBoolean("teste_logo_ao_ligar", true).apply()
        ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
        assertTrue(cima.requestFocus())   // sobe antes dos 400 ms em que o vigia junta as mudanças
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val nomes = Desfazer.lista(a).map { it.rotulo }
        assertEquals("nomes: $nomes", listOf("Configurações › Logo ao ligar a TV"), nomes)
    }
}
