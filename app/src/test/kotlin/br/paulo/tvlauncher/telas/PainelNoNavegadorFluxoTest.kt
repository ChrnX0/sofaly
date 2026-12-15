package br.paulo.tvlauncher.telas

import android.content.DialogInterface
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.ConectarClaudeActivity
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.backup.MudarDeTv
import br.paulo.tvlauncher.panel.PainelWeb
import br.paulo.tvlauncher.panel.PinSeguro
import br.paulo.tvlauncher.resources.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Configurações › Acesso remoto › Painel no navegador e Claude pela internet, sem TV (checklist 200, 201, 572 e 573;
 * 04/12/2026), na tela de verdade:
 * - 200 "Painel": sem PIN a chave não liga (manda definir o PIN); com PIN, desligar fecha a porta.
 * - 201 "PIN": TV nova pede o PIN duas vezes, grava e já liga o painel; dois PINs diferentes não gravam; trocar um PIN
 *   que existe pede o atual antes, e o errado não deixa trocar.
 * - 572 "Últimos acessos": "nenhum ainda" numa TV nova; com acessos, os 3 mais novos, com a ação e o resultado.
 * - 573 "Conectar (QR code)": abre a tela do passo a passo; sem PIN pede o PIN e não mostra QR; com o login do
 *   Tailscale pendente mostra o QR do login.
 * Ligar o painel abre a porta 8080 de verdade (o caminho do aparelho); cada teste a fecha no fim.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class PainelNoNavegadorFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val pin = "135790"

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        // O servidor do painel é estático e vive entre as classes de teste da mesma JVM: uma tela de primeira configuração
        // (QR) de outro teste deixa modoPrimeira ligado e, sem PIN, a porta aberta. No CI isso fez os testes que esperam
        // a porta fechada falharem (#1370, 04/12/2026). Começa sempre com tudo desligado.
        PainelWeb::class.java.getDeclaredField("modoPrimeira").apply { isAccessible = true }.setBoolean(PainelWeb, false)
        // A tela "Trazer de outra TV" (TelasTest a desenha antes, na mesma JVM) também deixa a porta aberta sem PIN
        // enquanto o convite vale (MudarDeTv.recebendo). Fecha o convite.
        MudarDeTv.parar(app)
        PainelArmazem.definirLigado(app, false)
        PainelWeb.ajustar(app)
        val ate = System.currentTimeMillis() + 5_000
        while (PainelWeb.ligado() && System.currentTimeMillis() < ate) esperar(100)
        assertFalse("a porta do painel começa fechada (podeLigar=${PainelArmazem.podeLigar(app)}, " +
            "temPin=${PainelArmazem.temPin(app)}, recebendo=${MudarDeTv.recebendo()})", PainelWeb.ligado())
    }

    @After fun fecharPorta() {
        PainelArmazem.definirLigado(app, false)
        PainelWeb.ajustar(app)
        esperar(300)
    }

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    // Fora do guiado (as duas colunas desligam o guiado) o valor vem com a seta: "Definido  ›"; no guiado, sozinho embaixo do nome.
    private fun temValor(v: View, valor: String) = textos(v).any { it == valor || it == "$valor  ›" }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun abrir(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, TvScreens.CONFIG_TAB_REMOTE)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    private fun linhaPainel(c: ConfigLauncherActivity) = linha(c.window.decorView, app.getString(R.string.cl_painel))!!
    // Com os grupos (duas colunas) todas as abas ficam na mesma árvore, e o Controle dos pais também tem uma linha "PIN"
    // (a do PIN dos pais, com cl_cf_pin_det). A do painel é a outra.
    private fun linhaPin(c: ConfigLauncherActivity): View {
        val titulo = app.getString(R.string.cl_cf_pin); val dosPais = app.getString(R.string.cl_cf_pin_det)
        fun achar(v: View): View? {
            if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo && dosPais !in textos(v)) return v
            return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { achar(g.getChildAt(it)) } }
        }
        return achar(c.window.decorView)!!
    }

    /** A caixa de PIN aberta agora: confere o título, digita [digitos] e aperta OK. */
    private fun digitarPin(titulo: String, digitos: String) {
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        val caixa = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertTrue("caixa \"$titulo\" aberta", caixa.isShowing)
        val t = textos(caixa.window!!.decorView)
        assertTrue("título \"$titulo\" na caixa: $t", t.any { it == titulo })
        fun campo(v: View): EditText? = v as? EditText ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { campo(g.getChildAt(it)) } }
        campo(caixa.window!!.decorView)!!.setText(digitos)
        caixa.getButton(DialogInterface.BUTTON_POSITIVE)!!.performClick()
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
    }

    private val tituloNovo get() = app.getString(R.string.cl_novo_pin, PinSeguro.MIN_DIGITOS, PinSeguro.MAX_DIGITOS)

    @Test fun semPinOPainelNaoLiga() {
        val c = abrir()
        val p = linhaPainel(c)
        assertEquals("${app.getString(R.string.cl_painel)}: ${app.getString(R.string.cl_desligado)}", p.contentDescription)
        assertTrue(textos(p).contains(app.getString(R.string.cl_painel_defina)))
        assertTrue("valor do PIN: ${textos(linhaPin(c))}", temValor(linhaPin(c), app.getString(R.string.cl_nao_definido)))
        p.performClick()
        esperar(1000)
        assertTrue("manda definir o PIN: ${textos(p)}", textos(p).contains(app.getString(R.string.cl_painel_pin_primeiro)))
        assertFalse(PainelArmazem.podeLigar(app))
        assertFalse("porta fechada", PainelWeb.ligado())
        c.finish()
    }

    @Test fun pinDuasVezesGravaELigaOPainelEDesligarFecha() {
        val c = abrir()
        linhaPin(c).performClick()
        digitarPin(tituloNovo, pin)
        digitarPin(app.getString(R.string.cl_pin_de_novo), pin)
        esperar(3000)   // PBKDF2 fora da thread da tela, depois a porta abre numa thread própria
        assertTrue("PIN gravado", PainelArmazem.temPin(app) && PainelArmazem.conferirPin(app, pin))
        assertTrue("valor do PIN: ${textos(linhaPin(c))}", temValor(linhaPin(c), app.getString(R.string.cl_definido)))
        val p = linhaPainel(c)
        assertEquals("definir o PIN liga o painel", "${app.getString(R.string.cl_painel)}: ${app.getString(R.string.cl_ligado)}", p.contentDescription)
        assertTrue("porta 8080 aberta", PainelWeb.ligado())

        p.performClick()
        esperar(1200)
        assertEquals("${app.getString(R.string.cl_painel)}: ${app.getString(R.string.cl_desligado)}", p.contentDescription)
        assertFalse(PainelArmazem.ligado(app))
        assertFalse("porta fechada", PainelWeb.ligado())
        assertTrue("desligado mostra o que faz: ${textos(p)}", textos(p).contains(app.getString(R.string.cl_painel_det)))
        c.finish()
    }

    @Test fun doisPinsDiferentesNaoGravam() {
        val c = abrir()
        linhaPin(c).performClick()
        digitarPin(tituloNovo, pin)
        digitarPin(app.getString(R.string.cl_pin_de_novo), "246801")
        esperar(500)
        assertFalse(PainelArmazem.temPin(app))
        assertTrue(textos(linhaPin(c)).contains(app.getString(R.string.cl_pin_nao_bateu)))
        assertFalse(PainelWeb.ligado())
        c.finish()
    }

    @Test fun trocarPinPedeOAtualEOErradoNaoDeixa() {
        PainelArmazem.definirPin(app, pin)
        val c = abrir()
        assertTrue("valor do PIN: ${textos(linhaPin(c))}", temValor(linhaPin(c), app.getString(R.string.cl_definido)))
        linhaPin(c).performClick()
        digitarPin(app.getString(R.string.cl_pin_atual), "999999")
        esperar(1500)
        val depois = ShadowDialog.getLatestDialog() as CaixaTv.Janela
        assertFalse("PIN errado não abre a caixa do PIN novo", depois.isShowing && textos(depois.window!!.decorView).contains(tituloNovo))
        assertTrue("o PIN continua o mesmo", PainelArmazem.conferirPin(app, pin))

        linhaPin(c).performClick()
        digitarPin(app.getString(R.string.cl_pin_atual), pin)
        esperar(1500)
        digitarPin(tituloNovo, "246801")
        digitarPin(app.getString(R.string.cl_pin_de_novo), "246801")
        esperar(3000)
        assertTrue("PIN novo vale", PainelArmazem.conferirPin(app, "246801"))
        assertFalse("o antigo não vale mais", PainelArmazem.conferirPin(app, pin))
        c.finish()
    }

    @Test fun ultimosAcessosMostraOsTresMaisNovos() {
        var c = abrir()
        val titulo = app.getString(R.string.cl_ultimos)
        fun bloco(c: ConfigLauncherActivity): List<String> {
            val t = textos(c.window.decorView)
            val i = t.indexOf(titulo)
            assertTrue("\"$titulo\" na aba: $t", i >= 0)
            return t.subList(i, minOf(t.size, i + 3))
        }
        assertTrue("TV nova: ${bloco(c)}", bloco(c).contains(app.getString(R.string.cl_nenhum_ainda)))
        c.finish()

        for (n in 1..4) PainelArmazem.registrar(app, "192.168.0.${10 + n}", "acao$n", "resultado$n")
        c = abrir()
        val b = bloco(c).joinToString("\n")
        for (n in 2..4) assertTrue("acesso $n na lista: $b", b.contains("192.168.0.${10 + n} · acao$n · resultado$n"))
        assertFalse("o mais velho (4º) não aparece: $b", b.contains("acao1"))
        assertTrue("o mais novo primeiro: $b", b.indexOf("acao4") < b.indexOf("acao2"))
        c.finish()
    }

    private fun telaConectar(c: ConfigLauncherActivity): ConectarClaudeActivity {
        linha(c.window.decorView, app.getString(R.string.cl_conectar_qr))!!.performClick()
        val pedido = shadowOf(c).nextStartedActivity
        assertEquals(ConectarClaudeActivity::class.java.name, pedido?.component?.className)
        val t = Robolectric.buildActivity(ConectarClaudeActivity::class.java, pedido).setup().get()
        esperar(1500)
        return t
    }

    private fun qr(v: View): ImageView? = v as? ImageView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { qr(g.getChildAt(it)) } }

    @Test fun conectarSemPinPedeOPinSemQr() {
        val c = abrir()
        val t = telaConectar(c)
        assertTrue(textos(t.window.decorView).contains(app.getString(R.string.cc_pin)))
        assertNull("sem QR", qr(t.window.decorView)!!.drawable)
        t.finish(); c.finish()
    }

    @Test fun conectarComLoginPendenteMostraOQrDoLogin() {
        PainelArmazem.definirPin(app, pin)
        // O Claude já ligado (só a chave: o servidor e o túnel de verdade não sobem no teste) e o túnel instalado.
        app.getSharedPreferences("mcp_seguro", android.content.Context.MODE_PRIVATE).edit().putBoolean("ligado", true).commit()
        // A pasta de libs nativas do APK (no aparelho, onde o libtsnet.so vem instalado).
        val libs = File(app.cacheDir, "libs-teste").apply { mkdirs() }
        shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName).applicationInfo!!.nativeLibraryDir = libs.path
        val bin = TunelTailscale.binario(app)
        bin.parentFile?.mkdirs(); bin.writeBytes(byteArrayOf(0))   // o túnel existe neste "aparelho"
        val campo = TunelTailscale::class.java.getDeclaredField("urlLogin").apply { isAccessible = true }
        campo.set(null, "https://login.tailscale.com/a/teste123")
        try {
            val c = abrir()
            val t = telaConectar(c)
            val tx = textos(t.window.decorView)
            assertTrue("passo do login: $tx", tx.contains(app.getString(R.string.cc_login)))
            val img = qr(t.window.decorView)!!
            assertNotNull("QR desenhado", img.drawable)
            assertEquals(View.VISIBLE, img.visibility)
            t.finish(); c.finish()
        } finally {
            campo.set(null, null); File(bin.path).delete()
        }
    }
}
