package br.paulo.tvlauncher.telas

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.HistoricoAvisos
import br.paulo.tvlauncher.PainelRapidoActivity
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * O painel rápido com o leitor de tela (Revisão na 483661, 02/12/2026): o "·" do cabeçalho era lido solto, os blocos
 * (Wi-Fi, Bluetooth...) não tinham nome próprio e o aviso "📶 Aparelho novo na rede" lia o emoji. Abre o painel com um
 * aviso antigo do histórico (título ainda com o emoji) e confere o que o TalkBack recebe.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PainelRapidoLeitorTest {

    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun cadaElementoTemNomeSemSimboloSolto() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val agora = System.currentTimeMillis()
        ctx.getSharedPreferences("aviso_tv_historico", Context.MODE_PRIVATE).edit().putString("lista",
            HistoricoAvisos.paraJson(listOf(HistoricoAvisos.Item("📶  Aparelho novo na rede", "Celular (192.168.0.9)", agora - 60_000)))).commit()
        val ctl = Robolectric.buildActivity(PainelRapidoActivity::class.java).setup()
        val raiz = ctl.get().window.decorView
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        try {
            val problemas = ArrayList<String>()
            val tiles = ArrayList<View>()
            fun temLetra(s: CharSequence) = s.codePoints().anyMatch { Character.isLetterOrDigit(it) }
            fun andar(v: View) {
                // Texto só de símbolo ("·") que o leitor leria solto, mesmo escondido agora (o "·" do clima aparece com o clima).
                if (v is TextView && v.text.isNotBlank() && !temLetra(v.text) && v.importantForAccessibility != View.IMPORTANT_FOR_ACCESSIBILITY_NO)
                    problemas += "símbolo solto lido pelo leitor: \"${v.text}\""
                if (v.visibility == View.VISIBLE && v.isFocusable && v !is android.widget.ScrollView && v !is android.widget.HorizontalScrollView) {
                    val nome = LeitorTela.nome(v)
                    if (v.contentDescription.isNullOrBlank() && v !is TextView) problemas += "sem nome próprio: ${v.javaClass.simpleName} \"$nome\""
                    if ("·" in nome) problemas += "\"·\" no nome falado: \"$nome\""
                    val primeiro = nome.codePointAt(0)
                    if (nome.isNotEmpty() && !Character.isLetterOrDigit(primeiro)) problemas += "nome falado começa com símbolo: \"$nome\""
                    if (v is ViewGroup && v.childCount == 3 && v.getChildAt(1) is TextView) tiles += v
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
            }
            andar(raiz)
            assertEquals("Painel rápido com o leitor de tela:\n" + problemas.joinToString("\n"), emptyList<String>(), problemas)
            // Os blocos: o nome é o do bloco (Wi-Fi, Bluetooth, Timer...), e o de liga/desliga diz o estado.
            assertTrue("blocos achados: ${tiles.size}", tiles.size >= 6)
            val nomes = tiles.map { it.contentDescription.toString() }
            assertTrue(nomes.toString(), nomes.any { it.startsWith("Wi-Fi") } && nomes.any { it.startsWith("Bluetooth") })
            val estados = tiles.mapNotNull { it.stateDescription?.toString() }
            assertTrue("Visita e Filtro noturno dizem o estado: $estados", estados.isNotEmpty())
            // O aviso antigo: o leitor diz o título sem o emoji.
            val focaveis = ArrayList<View>().also { raiz.addFocusables(it, View.FOCUS_DOWN) }
            assertTrue(focaveis.map { LeitorTela.nome(it) }.toString(),
                focaveis.any { LeitorTela.nome(it).startsWith("Sofaly, ") && "Aparelho novo na rede" in LeitorTela.nome(it) })
        } finally {
            ctl.pause().stop().destroy()
            ctx.getSharedPreferences("aviso_tv_historico", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
