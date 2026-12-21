package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Itens 183-189 (aba Família, controle parental), provados sem TV (04/12/2026): as linhas existem e cada toque grava a
 * regra certa. O PIN dos pais é dado como já digitado (pinValidoAte); o fluxo do PIN em si tem os testes dele
 * (PinSoControleTest, TentativasPinTest). Não confere o desenho na TV. Só roda com -Ptelas.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@org.robolectric.annotation.Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class FamiliaControleParentalTelaTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val ABA_FAMILIA = 2

    private fun abrir(): ConfigLauncherActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        br.paulo.tvlauncher.home.SplashOverlay.setEnabled(app, false)
        val intent = Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, ABA_FAMILIA)
        val a = Robolectric.buildActivity(ConfigLauncherActivity::class.java, intent).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        assertEquals(ABA_FAMILIA, a.abaMontada)
        return a
    }

    /** O PIN dos pais já foi digitado: os toques seguintes não abrem a caixa do PIN. */
    private fun pinJaDigitado(a: ConfigLauncherActivity) {
        val f = ConfigLauncherActivity::class.java.getDeclaredField("pinValidoAte")
        f.isAccessible = true
        f.setLong(a, System.currentTimeMillis() + 10 * 60_000L)
    }

    /** A linha (LinhaCfg) cujo título é [texto], só dentro do conteúdo da aba (o menu das abas também tem textos). */
    private fun linha(v: View, texto: String): View? {
        if (v is TextView && v.text.toString() == texto) {
            var p: View? = v
            while (p != null && p.javaClass.simpleName != "LinhaCfg") p = p.parent as? View
            if (p != null) return p
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) linha(v.getChildAt(i), texto)?.let { return it }
        return null
    }

    private fun raiz(a: ConfigLauncherActivity) = a.window.decorView

    private fun tocar(a: ConfigLauncherActivity, titulo: Int) {
        val l = linha(raiz(a), app.getString(titulo))
        assertNotNull("linha \"${app.getString(titulo)}\" na aba Família", l)
        l!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
    }

    @Test fun semPinAAbaPedeParaDefinirOPin() {
        val a = abrir()
        assertNotNull(linha(raiz(a), app.getString(R.string.cl_definir_pin)))
        assertTrue("sem PIN não há chave do controle parental", linha(raiz(a), app.getString(R.string.cl_aba_parental)) == null)
        a.finish()
    }

    @Test fun comPinMostraAsLinhasDoControleParental() {
        PainelArmazem.definirPin(app, "123456")
        val a = abrir()
        for (t in listOf(R.string.cl_aba_parental, R.string.cfg_infantil, R.string.idade_titulo)) {
            assertNotNull("falta a linha \"${app.getString(t)}\"", linha(raiz(a), app.getString(t)))
        }
        a.finish()
    }

    @Test fun controleParentalLigaEDesliga() {
        PainelArmazem.definirPin(app, "123456")
        val a = abrir(); pinJaDigitado(a)
        assertFalse(PlayerArmazem.parental(app).ligado)
        tocar(a, R.string.cl_aba_parental)
        assertTrue("1º toque liga", PlayerArmazem.parental(app).ligado)
        tocar(a, R.string.cl_aba_parental)
        assertFalse("2º toque desliga", PlayerArmazem.parental(app).ligado)
        a.finish()
    }

    @Test fun modoInfantilLigaEDesligaSemMexerNoResto() {
        PainelArmazem.definirPin(app, "123456")
        PlayerArmazem.definirParental(app, PlayerArmazem.parental(app).copy(ligado = true, infantis = setOf("Desenhos")))
        val a = abrir(); pinJaDigitado(a)
        tocar(a, R.string.cfg_infantil)
        var r = PlayerArmazem.parental(app)
        assertTrue(r.infantil)
        assertTrue("o controle e as categorias infantis ficam como estavam", r.ligado && r.infantis == setOf("Desenhos"))
        tocar(a, R.string.cfg_infantil)
        r = PlayerArmazem.parental(app)
        assertFalse(r.infantil)
        a.finish()
    }

    @Test fun liberarTodosOsCanaisZeraBloqueiosEMantemOModoInfantil() {
        // Só aparece fora da Play (a lista de canais vem das contas de TV): a CI do app de teste não é Play.
        PainelArmazem.definirPin(app, "123456")
        PlayerArmazem.definirParental(app, PlayerArmazem.parental(app).copy(
            canais = setOf("c1", "c2"), grupos = setOf("Adulto"), infantil = true, infantis = setOf("Desenhos")))
        val a = abrir(); pinJaDigitado(a)
        tocar(a, R.string.cl_liberar_todos)
        val caixa = ShadowDialog.getLatestDialog()
        assertNotNull("a pergunta de confirmação abre", caixa)
        val sim = linha2(caixa.window!!.decorView, app.getString(R.string.cl_liberar))
        assertNotNull(sim)
        sim!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val r = PlayerArmazem.parental(app)
        assertTrue("canais liberados", r.canais.isEmpty() && r.grupos.isEmpty())
        assertTrue("o modo infantil e as categorias infantis ficam", r.infantil && r.infantis == setOf("Desenhos"))
        a.finish()
    }

    /** Sobe da palavra até quem recebe o toque (o item da lista de escolha). */
    private fun clicavel(v: View, texto: String): View? {
        val t = linha2(v, texto) ?: return null
        var p: View? = t
        while (p != null && !p.hasOnClickListeners()) p = p.parent as? View
        return p ?: t
    }

    private fun campo(v: View): android.widget.EditText? {
        if (v is android.widget.EditText) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) campo(v.getChildAt(i))?.let { return it }
        return null
    }

    /** Digita [pin] na caixa de PIN que está aberta e aperta OK. */
    private fun digitar(pin: String) {
        val caixa = ShadowDialog.getLatestDialog()
        assertNotNull("a caixa do PIN abre", caixa)
        val raiz = caixa.window!!.decorView
        campo(raiz)!!.setText(pin)
        linha2(raiz, "OK")!!.performClick()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
    }

    private fun esperar(ate: () -> Boolean): Boolean {
        val fim = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < fim) {
            ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
            if (ate()) return true
            Thread.sleep(50)
        }
        return ate()
    }

    @Test fun idadeMaximaEscolheDaLista() {
        PainelArmazem.definirPin(app, "123456")
        val a = abrir(); pinJaDigitado(a)
        assertEquals(br.paulo.tvlauncher.family.Classificacao.DESLIGADA, PlayerArmazem.parental(app).idadeMax)
        tocar(a, R.string.idade_titulo)
        val lista = ShadowDialog.getLatestDialog()
        assertNotNull("a lista de idades abre", lista)
        for (i in listOf(app.getString(R.string.idade_so_categorias), app.getString(R.string.idade_livre), app.getString(R.string.idade_anos, 12)))
            assertNotNull("falta a opção \"$i\"", linha2(lista.window!!.decorView, i))
        clicavel(lista.window!!.decorView, app.getString(R.string.idade_anos, 12))!!.performClick()
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)
        assertEquals(12, PlayerArmazem.parental(app).idadeMax)
        a.finish()
    }

    @Test fun pinDasCriancasGravaQuandoOsDoisConferem() {
        PainelArmazem.definirPin(app, "123456")
        val a = abrir(); pinJaDigitado(a)
        assertFalse(PainelArmazem.temPinFamilia(app))
        tocar(a, R.string.fam_pin)
        digitar("654321")
        digitar("654321")
        assertTrue("PIN das crianças gravado", esperar { PainelArmazem.temPinFamilia(app) })
        a.finish()
    }

    @Test fun pinDasCriancasNaoGravaSeOsDoisDiferem() {
        PainelArmazem.definirPin(app, "123456")
        val a = abrir(); pinJaDigitado(a)
        tocar(a, R.string.fam_pin)
        digitar("654321")
        digitar("654322")
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)
        assertFalse(PainelArmazem.temPinFamilia(app))
        a.finish()
    }

    @Test fun pinDasCriancasIgualAoDoPainelNaoVale() {
        PainelArmazem.definirPin(app, "123456")
        val a = abrir(); pinJaDigitado(a)
        tocar(a, R.string.fam_pin)
        digitar("123456")
        digitar("123456")
        Thread.sleep(2000)
        ShadowLooper.idleMainLooper(1000, TimeUnit.MILLISECONDS)
        assertFalse("igual ao PIN do painel é recusado", PainelArmazem.temPinFamilia(app))
        a.finish()
    }

    private fun linha2(v: View, texto: String): View? {
        if (v is TextView && v.text.toString() == texto) return v
        if (v is ViewGroup) for (i in 0 until v.childCount) linha2(v.getChildAt(i), texto)?.let { return it }
        return null
    }
}
