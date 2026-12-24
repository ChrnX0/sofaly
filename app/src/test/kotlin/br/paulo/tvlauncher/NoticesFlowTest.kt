package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ScreenTestKit.clickable
import br.paulo.tvlauncher.ScreenTestKit.texts
import br.paulo.tvlauncher.ScreenTestKit.waitFor
import br.paulo.tvlauncher.family.FamiliaConectada
import br.paulo.tvlauncher.resources.R
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowWindowManagerImpl

/** Recados e lembretes que se perdiam no caminho (rodada de depuração, 24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class NoticesFlowTest {
    class Servico : AccessibilityService() {
        override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
        override fun onInterrupt() {}
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val rapidos = ArrayList<Pair<String, String>>()
    private var antesDisplay: TvNotice.Display? = null
    private var antesServico: (() -> AccessibilityService?)? = null

    @Before fun prepara() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        antesDisplay = TvNotice.display; antesServico = TvAccessibility.source
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: android.graphics.Bitmap?, icon: android.graphics.drawable.Drawable?, history: Boolean,
                              priority: br.paulo.tvlauncher.alarm.NaoPerturbe.Tipo, seenId: String?) = TvNotice.Result.SHOWN
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) { rapidos += title to text }
        }
    }

    @After fun restaura() { TvNotice.display = antesDisplay; TvAccessibility.source = antesServico }

    private fun tela(acesa: Boolean) = shadowOf(app.getSystemService(PowerManager::class.java)).setIsInteractive(acesa)
    private val guardado get() = app.getSharedPreferences("aviso_tv", Context.MODE_PRIVATE)

    /**
     * Recado que chegou com a tela apagada: se a tela acende enquanto o serviço de acessibilidade está fora (o launcher
     * acabou de reiniciar), ele continua guardado; quando o serviço volta, é entregue.
     */
    @Test fun recadoGuardadoSobreviveAoServicoForaEEEntregueNaVolta() {
        val servico = Robolectric.buildService(Servico::class.java).get()
        TvAccessibility.source = { servico }
        tela(false)
        assertEquals(AvisoTv.Resultado.GUARDADO,
            AvisoTv.mostrar(app, "Recado da Ana", "O jantar está pronto", 30, som = false, guardarSeApagada = true, historico = false))
        ShadowLooper.idleMainLooper()
        TvAccessibility.source = { null }
        tela(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        ShadowLooper.idleMainLooper(5, java.util.concurrent.TimeUnit.SECONDS)
        assertTrue("sem o serviço nada foi mostrado, então o recado fica", "Recado da Ana" in guardado.all.toString())
        TvAccessibility.source = { servico }
        AvisoTv.retomar(app)
        assertTrue("o recado não foi entregue na volta", waitFor { guardado.all.isEmpty() })
    }

    /**
     * Dois avisos com a tela apagada: o segundo ("Aparelho novo na rede") não apaga o recado da família. Ao acender aparecem
     * os dois, um por vez; Voltar no primeiro chama o segundo.
     */
    @Test fun avisosGuardadosAparecemTodosUmPorVez() {
        val servico = Robolectric.buildService(Servico::class.java).get()
        TvAccessibility.source = { servico }
        tela(false)
        for ((t, x) in listOf("Recado da Ana" to "O jantar está pronto", "Aparelho novo na rede" to "Celular"))
            AvisoTv.mostrar(app, t, x, 30, som = false, guardarSeApagada = true, historico = false)
        ShadowLooper.idleMainLooper()
        val janelas = Shadow.extract<ShadowWindowManagerImpl>(servico.getSystemService(WindowManager::class.java))
        fun naTela() = janelas.views.flatMap { texts(it) }
        tela(true)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        ShadowLooper.idleMainLooper(4, TimeUnit.SECONDS)
        assertTrue("o recado da Ana sumiu: ${naTela()}", naTela().any { "Recado da Ana" in it })
        assertTrue("um por vez: ${naTela()}", naTela().none { "Aparelho novo" in it })
        assertTrue(AvisoTv.teclaVoltar(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertTrue("o segundo não veio: ${naTela()}", naTela().any { "Aparelho novo" in it })
        ShadowLooper.idleMainLooper(40, TimeUnit.SECONDS)
        assertTrue("sobrou aviso: ${naTela()}", naTela().isEmpty())
        assertTrue(guardado.all.isEmpty())
    }

    /** A TV já mostra um lembrete e chega a hora de outro programa: a pergunta passa a ser a do novo. */
    @Test fun segundoLembreteTomaATelaEOPrimeiroViraAviso() {
        fun pedido(canal: String, titulo: String) = Intent(app, LembreteActivity::class.java)
            .putExtra("canal", canal).putExtra("nome", "Canal $canal").putExtra("titulo", titulo).putExtra("inicio", System.currentTimeMillis())
        val c = Robolectric.buildActivity(LembreteActivity::class.java, pedido("1", "Jornal")).setup()
        assertTrue(texts(c.get().window.decorView).any { "Jornal" in it })
        c.newIntent(pedido("2", "Final do campeonato"))
        val agora = texts(c.get().window.decorView)
        assertTrue("o 2º lembrete não apareceu: $agora", agora.any { "Final do campeonato" in it })
        assertTrue("o 1º sumiu sem aviso: $rapidos", rapidos.any { "Jornal" in it.second })
    }

    /** Uma foto quebrada (cabeçalho de PNG, resto lixo) é recusada sem gastar a cota do dia nem deixar um "visto" pendurado. */
    @Test fun fotoQueNaoAbreNaoGastaACota() {
        val quebrada = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) + ByteArray(200) { 7 }
        val rid = "0123456789abcdef0123456789abcdef"
        assertEquals("foto", FamiliaConectada.receber(app, "Ana", null, quebrada, rid))
        val prefs = app.getSharedPreferences("familia_link", Context.MODE_PRIVATE)
        assertEquals("a cota do dia foi gasta", 0, prefs.getInt("quantos", 0))
        assertEquals("ficou um recado sem conteúdo em \"visto\"", 0, FamiliaVistos.lista(app).size)
    }

    /** "Como funciona?" aberto pelas Configurações: Voltar devolve às Configurações, não à pergunta do primeiro uso. */
    @Test fun voltarDoDetalheVoltaParaDeOndeVeio() {
        val i = Intent(app, HelpOtherHomesActivity::class.java).putExtra(HelpOtherHomesActivity.EXTRA_MODE, HelpOtherHomesActivity.MODE_SETTINGS)
        val a = Robolectric.buildActivity(HelpOtherHomesActivity::class.java, i).setup().get()
        val antes = texts(a.window.decorView)
        clickable(a.window.decorView, a.getString(R.string.hoh_start)).performClick()
        assertTrue(texts(a.window.decorView) != antes)
        @Suppress("DEPRECATION") a.onBackPressed()
        assertEquals(antes, texts(a.window.decorView))
    }
}
