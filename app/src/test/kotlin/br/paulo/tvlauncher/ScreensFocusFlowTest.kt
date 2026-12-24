package br.paulo.tvlauncher

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.panel.WebPush
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.family.ModoHospede
import br.paulo.tvlauncher.ScreenTestKit.all
import br.paulo.tvlauncher.ScreenTestKit.clickable
import br.paulo.tvlauncher.ScreenTestKit.press
import br.paulo.tvlauncher.ScreenTestKit.texts
import br.paulo.tvlauncher.ScreenTestKit.waitFor
import br.paulo.tvlauncher.family.FamiliaConectada
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowProcess
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** O foco e o botão que a pessoa precisa continuam ao alcance do controle (rodada de depuração, 24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class ScreensFocusFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun prepara() = InstrumentationRegistry.getInstrumentation().setInTouchMode(false)

    @After fun limpa() {
        Extras.definir(app, Extras.Chave.MODO_SIMPLES, false)
        ModoHospede.definirRegras(app, "")
    }

    /** As regras da casa vão até 600 caracteres: o "OK" fica inteiro na tela e ▼ rola o texto sem tirar o foco dele. */
    @Test fun boasVindasComRegrasLongasMantemOOkNaTela() {
        ModoHospede.definirRegras(app, "Tire os sapatos na entrada, por favor.\n".repeat(20))
        val a = Robolectric.buildActivity(HospedeBoasVindasActivity::class.java).setup().get()
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        val ok = clickable(a.window.decorView, a.getString(R.string.hos_bv_ok))
        val visivel = Rect()
        assertTrue("o OK está fora da tela", ok.getGlobalVisibleRect(visivel))
        assertEquals("o OK está cortado", ok.height, visivel.height())
        assertTrue(ok.height > 0 && ok.isFocused)
        press(a, KeyEvent.KEYCODE_DPAD_DOWN)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val rolagem = all(a.window.decorView).filterIsInstance<android.widget.ScrollView>().single()
        rolagem.computeScroll()   // na TV quem chama é o desenho de cada quadro
        assertTrue("▼ não rolou as regras", rolagem.scrollY > 0)
        assertTrue(ok.isFocused)
    }

    /** Ligar uma opção da família conectada refaz a tela: o foco volta à mesma linha, não ao botão do fim. */
    @Test fun familiaConectadaDevolveOFocoALinha() {
        FamiliaConectada.novoLink(app)
        val c = Robolectric.buildActivity(FamiliaConectadaActivity::class.java).setup()
        fun focaveis(a: Activity) = all(a.window.decorView).filter { it.isFocusable && it.isClickable && it.isShown }
        val antes = focaveis(c.get())
        val i = antes.indexOfFirst { !it.isFocused }
        assertTrue("a tela tem mais de uma linha", i >= 0)
        assertTrue(antes[i].requestFocus())
        c.recreate()
        ShadowLooper.idleMainLooper()
        assertEquals(i, focaveis(c.get()).indexOfFirst { it.isFocused })
    }

    private fun celularInscrito() {
        val kp = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val erro = Avisos.inscrever(app, JSONObject().put("endpoint", "https://fcm.googleapis.com/fcm/send/abc123").put("keys", JSONObject()
            .put("p256dh", WebPush.b64url(WebPush.cru(kp.public))).put("auth", WebPush.b64url(ByteArray(16) { it.toByte() }))), "Celular da Ana")
        assertNull(erro)
    }

    /**
     * "Pedir ajuda" apertado três vezes antes da resposta é um pedido só (um envio, uma resposta na tela), e o botão
     * volta a valer depois dela. Aqui não há Keystore: o envio falha sempre, e cada pedido termina num aviso.
     */
    @Test fun pedirAjudaRepetidoMandaUmSo() {
        val respostas = CopyOnWriteArrayList<String>()
        val antes = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: Bitmap?, icon: Drawable?, history: Boolean, priority: NaoPerturbe.Tipo, seenId: String?) = TvNotice.Result.SHOWN
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) { respostas += text }
        }
        try {
            celularInscrito()
            Extras.definir(app, Extras.Chave.MODO_SIMPLES, true)
            val a = Robolectric.buildActivity(ModoSimplesActivity::class.java).setup().get()
            val nome = a.getString(R.string.ms_pedir_ajuda)
            assertTrue(waitFor { texts(a.window.decorView).any { nome in it } })
            repeat(3) { clickable(a.window.decorView, nome).performClick() }
            assertTrue("o pedido não terminou", waitFor { respostas.isNotEmpty() })
            waitFor(1_500) { respostas.size > 1 }
            assertEquals(listOf(a.getString(R.string.ms_ninguem_recebeu)), respostas.toList())
            clickable(a.window.decorView, nome).performClick()
            assertTrue("o botão não voltou a valer", waitFor { respostas.size == 2 })
        } finally { TvNotice.display = antes }
    }

    /** Relatar um problema: ao enviar, o foco vai para "Fechar"; antes caía no campo de texto e abria o teclado. */
    @Test fun relatarProblemaNaoCaiNoCampoDeTexto() {
        val a = Robolectric.buildActivity(RelatarProblemaActivity::class.java).setup().get()
        val enviar = clickable(a.window.decorView, a.getString(R.string.rel_enviar))
        enviar.requestFocus()
        enviar.performClick()
        assertTrue("foco em ${a.window.decorView.findFocus()}", clickable(a.window.decorView, a.getString(R.string.fp_fechar)).isFocused)
    }

    /** Cofre restaurado com a tela já fechada: o processo reinicia do mesmo jeito (senão o app grava o velho por cima). */
    @Test fun restaurarOCofreReiniciaMesmoComATelaFechada() {
        ShadowProcess.clearKilledProcesses()
        val c = Robolectric.buildActivity(VaultActivity::class.java).setup()
        val a = c.get()
        c.pause().stop().destroy()
        a.javaClass.methods.first { it.name.startsWith("terminouRestaurar") }.invoke(a, null as String?)
        ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS)
        assertTrue(ShadowProcess.wasKilled(android.os.Process.myPid()))
    }

    // ---------------------------------------------------------------- permissões

    private val fina = android.Manifest.permission.ACCESS_FINE_LOCATION

    /** A localização exata sai junto com a aproximada (do Android 12 em diante, sozinha o sistema pode ignorar o pedido). */
    @Test fun localizacaoExataPedeAAproximadaJunto() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertTrue(PermissionAsk.ask(a, arrayOf(fina), 7))
        assertEquals(setOf(fina, android.Manifest.permission.ACCESS_COARSE_LOCATION), shadowOf(a).lastRequestedPermission.requestedPermissions.toSet())
    }

    /** Negada de vez: o Android não mostra mais a pergunta, então o OK abre os detalhes do app em vez de não fazer nada. */
    @Test fun permissaoNegadaDeVezAbreOsDetalhesDoApp() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val pm = shadowOf(app.packageManager)
        pm.getInternalMutablePackageInfo(app.packageName).firstInstallTime = 1_700_000_000_000L
        assertTrue("a 1ª vez pergunta", PermissionAsk.ask(a, arrayOf(fina), 7))
        pm.setShouldShowRequestPermissionRationale(fina, true)   // negou uma vez: o Android passa a dizer "explique"
        PermissionAsk.answered(a, arrayOf(fina))
        assertTrue("a 2ª vez ainda pergunta", PermissionAsk.ask(a, arrayOf(fina), 7))
        pm.setShouldShowRequestPermissionRationale(fina, false)   // negou de novo: não pergunta mais
        PermissionAsk.answered(a, arrayOf(fina))
        assertTrue(!PermissionAsk.ask(a, arrayOf(fina), 7))
        assertEquals(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, shadowOf(a).nextStartedActivity.action)
    }
}
