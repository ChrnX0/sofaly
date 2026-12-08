package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
import java.io.File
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
 * "Acesso a todos os arquivos" na Play (08/12/2026): a permissão fica declarada, quem concede é a pessoa pela tela do
 * Android, depois de um aviso com "Concordo". Prova o aviso (foco, botões, intents) e que a Play não usa appops pelo shell.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class ArquivosAvisoPlayTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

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

    @Test fun focoComecaEmAgoraNaoEFechaSemAbrirNada() {
        val a = Robolectric.buildActivity(ArquivosAvisoActivity::class.java).setup().get()
        val agoraNao = achar(raiz(a), app.getString(R.string.acc_aviso_nao))
        assertNotNull(agoraNao)
        assertTrue("o foco começa em Agora não: ninguém concorda sem querer", agoraNao!!.isFocused)
        agoraNao.performClick()
        assertTrue(a.isFinishing)
        assertNull("Agora não não abre a tela do sistema", shadowOf(a).nextStartedActivity)
    }

    @Test fun concordoAbreATelaDoAndroidNaLinhaDoApp() {
        val a = Robolectric.buildActivity(ArquivosAvisoActivity::class.java).setup().get()
        val concordo = achar(raiz(a), app.getString(R.string.acc_aviso_sim))
        assertNotNull(concordo)
        assertFalse("Concordo não é o foco inicial", concordo!!.isFocused)
        concordo.performClick()
        val i = shadowOf(a).nextStartedActivity
        assertNotNull(i)
        assertEquals(ArquivosAvisoActivity.ACAO_POR_APP, i.action)
        assertEquals("package:" + app.packageName, i.dataString)
        assertTrue(a.isFinishing)
    }

    @Test fun avisoDizOQueFazEOCaminho() {
        val a = Robolectric.buildActivity(ArquivosAvisoActivity::class.java).setup().get()
        assertNotNull(achar(raiz(a), app.getString(R.string.arq_aviso_titulo)))
        assertNotNull(achar(raiz(a), app.getString(R.string.arq_aviso_texto).take(30)))
        assertNotNull(achar(raiz(a), app.getString(R.string.arq_aviso_onde)))
    }

    @Test fun naPlayNaoSeConcedePorShell() {
        val k = CodeSource.file("PainelArquivos.kt").readText()
        val play = k.indexOf("if (BuildConfig.PLAY) { avisarFalta(ctx); return false }")
        val shell = k.indexOf("appops set --uid")
        assertTrue("garantirAcesso precisa sair antes do appops na Play", play in 1 until shell)
    }

    @Test fun storageActivityPedeOAvisoNaPlay() {
        val k = CodeSource.file("StorageActivity.kt").readText()
        assertTrue(k.contains("PainelArquivos.faltaPedirNaPlay()"))
        assertTrue(k.contains("TvScreens.FILES_ACCESS_DISCLOSURE"))
    }

    @Test fun todasAsLinguasTemOsTextosDoAviso() {
        val pastas = res.listFiles { d -> d.isDirectory && File(d, "strings_arquivos_aviso.xml").isFile }!!
        assertTrue("poucas línguas: ${pastas.size}", pastas.size >= 28)
        val re = { n: String -> Regex("""<string name="$n">([^<]+)</string>""") }
        val en = File(res, "values/strings_arquivos_aviso.xml").readText()
        for (d in pastas.filter { it.name != "values" }) {
            val t = File(d, "strings_arquivos_aviso.xml").readText()
            for (n in listOf("arq_aviso_titulo", "arq_aviso_texto", "arq_aviso_onde")) {
                val v = re(n).find(t)?.groupValues?.get(1)
                assertTrue("${d.name} sem $n", v != null && v.length > 10)
                assertTrue("${d.name}: $n igual ao inglês", v != re(n).find(en)!!.groupValues[1])
            }
        }
    }

    @Test fun servicosEmSegundoPlanoAvisamEmVezDeSoDarErro() {
        val k = CodeSource.file("PainelArquivos.kt").readText()
        assertTrue("aviso limitado a 1 por hora", k.contains("INTERVALO_AVISO_MS = 60L * 60 * 1000"))
        assertTrue(k.contains("TvNotice.quick(ctx"))
        // as mensagens de erro (painel web, MCP) não falam de shell na Play
        assertTrue(CodeSource.file("PanelFiles.kt").readText().contains("PainelArquivos.mensagemSemAcesso()"))
        assertTrue(CodeSource.file("McpPoder.kt").readText().contains("PainelArquivos.FALTA_NA_PLAY"))
        assertTrue(CodeSource.file("McpPoder2.kt").readText().contains("PainelArquivos.FALTA_NA_PLAY"))
        // a linha em Configurações leva à tela de permissão
        assertTrue(CodeSource.file("StorageActivity.kt").readText().contains("R.string.arq_aviso_titulo"))
    }

    @Test fun todasAsLinguasTemOAvisoDeFalta() {
        val pastas = res.listFiles { d -> d.isDirectory && File(d, "strings_arquivos_falta.xml").isFile }!!
        assertTrue("poucas línguas: ${pastas.size}", pastas.size >= 28)
        val re = Regex("""<string name="arq_falta">([^<]+)</string>""")
        val en = re.find(File(res, "values/strings_arquivos_falta.xml").readText())!!.groupValues[1]
        for (d in pastas.filter { it.name != "values" }) {
            val v = re.find(File(d, "strings_arquivos_falta.xml").readText())?.groupValues?.get(1)
            assertTrue("${d.name} sem texto", v != null && v.length > 20)
            assertTrue("${d.name} igual ao inglês", v != en)
        }
    }

    @Test fun painelTemAFraseDeFaltaEmTodasAsLinguas() {
        val frase = Regex("""FALTA_NA_PLAY = "([^"]+)"""").find(CodeSource.file("PainelArquivos.kt").readText())!!.groupValues[1]
        val dir = File(CodeSource.repo, "app/src/main/assets/painel")
        val arquivos = dir.listFiles { f -> f.name.matches(Regex("i18n-[a-z]+\\.js")) }!!
        assertTrue(arquivos.size >= 26)
        for (f in arquivos) assertTrue("${f.name} sem a frase", f.readText().contains("\"$frase\":"))
    }
}
