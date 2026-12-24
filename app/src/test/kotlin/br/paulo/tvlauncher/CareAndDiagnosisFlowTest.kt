package br.paulo.tvlauncher

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.view.KeyEvent
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.ScreenTestKit.clickable
import br.paulo.tvlauncher.ScreenTestKit.waitFor
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.family.CuidarDeLongeTv
import br.paulo.tvlauncher.observer.Diagnostico
import br.paulo.tvlauncher.observer.SofyGuard
import br.paulo.tvlauncher.observer.SofyGuardTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.util.Calendar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowNetwork
import org.robolectric.shadows.ShadowNetworkCapabilities

/** Cuidar de longe, a dica de quem se perdeu e o diagnóstico com a TV no cabo (rodada de depuração, 24/12/2026). */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class CareAndDiagnosisFlowTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val rapidos = ArrayList<String>()
    private var antesDisplay: TvNotice.Display? = null

    @Before fun prepara() {
        antesDisplay = TvNotice.display
        TvNotice.display = object : TvNotice.Display {
            override fun show(ctx: Context, title: String, text: String, seconds: Int, sound: Boolean, keepIfScreenOff: Boolean,
                              image: android.graphics.Bitmap?, icon: android.graphics.drawable.Drawable?, history: Boolean,
                              priority: br.paulo.tvlauncher.alarm.NaoPerturbe.Tipo, seenId: String?) = TvNotice.Result.SHOWN
            override fun quick(ctx: Context, title: String, text: String, seconds: Int) { rapidos += title }
        }
    }

    @After fun restaura() { TvNotice.display = antesDisplay; RedeDeTeste.desligar() }

    /** Pelo caminho da tela e do painel ([CuidarDeLongeTv.mudar]): a hora de hoje que já passou não vale. */
    @Test fun lembreteCriadoPelaTvNaoCobraAHoraQueJaPassou() {
        val agora = System.currentTimeMillis()
        val c = Calendar.getInstance().apply { timeInMillis = agora - 60 * 60_000L }   // uma hora atrás
        val nova = CuidarDeLongeTv.mudar(app) {
            it.copy(lembretes = CuidarDeLonge.salvarLembrete(it.lembretes, CuidarDeLonge.Lembrete(0, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), texto = "Remédio")))
        }
        assertEquals(1, nova.lembretes.size)
        val lida = CuidarDeLongeTv.config(app)
        assertEquals("o que devolve é o que ficou gravado", nova.lembretes, lida.lembretes)
        val devidos = CuidarDeLonge.devidos(lida, CuidarDeLongeTv.estado(app), agora, c.timeZone)
        assertTrue("abriu na hora um lembrete de uma hora atrás: $devidos", devidos.isEmpty())
    }

    /** O relógio conta desde o boot: na 1ª meia hora com a TV ligada a dica também tem de sair. */
    @Test fun quemSePerdeLogoDepoisDeLigarRecebeADica() {
        repeat(SofyGuard.LOST_BACKS) { SofyGuardTv.key(app, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)) }
        assertEquals(listOf(app.getString(R.string.sofy_lost_title)), rapidos)
        repeat(SofyGuard.LOST_BACKS) { SofyGuardTv.key(app, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)) }
        assertEquals("no máximo uma a cada meia hora", 1, rapidos.size)
    }

    private fun redes(vararg transportes: Int) {
        val cm = shadowOf(app.getSystemService(ConnectivityManager::class.java))
        cm.clearAllNetworks()
        transportes.forEachIndexed { i, t ->
            val rede = ShadowNetwork.newInstance(500 + i)
            @Suppress("DEPRECATION")
            cm.addNetwork(rede, app.getSystemService(ConnectivityManager::class.java).activeNetworkInfo)
            cm.setNetworkCapabilities(rede, ShadowNetworkCapabilities.newInstance().also {
                shadowOf(it).addTransportType(t); shadowOf(it).addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            })
        }
    }

    /** TV no cabo: o diagnóstico dizia "Wi-Fi desconectado", "o Android NÃO validou" e punha a culpa no Wi-Fi. */
    @Test fun diagnosticoDaTvNoCaboNaoCulpaOWifi() {
        RedeDeTeste.ligar { url -> if ("generate_204" in url) "ok" else null }
        redes(NetworkCapabilities.TRANSPORT_ETHERNET)
        val rede = Diagnostico.wifi(app)
        assertEquals(Diagnostico.CABO, rede.titulo)
        assertNotEquals(app.getString(R.string.diag_wifi_desc), rede.detalhe)
        val net = Diagnostico.internet(app).detalhe
        assertTrue(net, app.getString(R.string.diag_validou) in net)
        // sem rede nenhuma, o Wi-Fi continua sendo o culpado
        redes()
        assertEquals(app.getString(R.string.diag_wifi_desc), Diagnostico.wifi(app).detalhe)
    }

    /** Plugins: voltar da Play Store (ou escolher um pacote de ícones) refaz a tela, e o foco fica na mesma linha. */
    @Test fun voltarAosPluginsMantemOFocoNaLinha() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val c = Robolectric.buildActivity(PluginsActivity::class.java).setup()
        val a = c.get()
        fun linha(): View? = runCatching { clickable(a.window.decorView, app.getString(R.string.tvr_somar)) }.getOrNull()
        assertTrue("a tela não chegou a montar", waitFor { linha() != null })
        // entra na seção da loja pelo trilho, como a pessoa
        clickable(a.window.decorView, app.getString(R.string.tvr_loja)).requestFocus()
        ShadowLooper.idleMainLooper()
        val antes = linha()!!
        assertTrue(antes.requestFocus())
        c.pause().stop().restart().start().resume()
        assertTrue("a tela não se refez", waitFor { linha() !== antes && linha() != null })
        assertTrue("o foco saiu da linha", waitFor { linha()!!.isFocused })
        c.pause().stop().destroy()
    }

    /** Salvar ou abrir arquivo para outro app: pasta só com arquivos de outro tipo mostrava uma tela em branco. */
    @Test fun pastaSemNadaDoTipoPedidoDizQueNaoHaOQueEscolher() {
        val pasta = java.io.File(android.os.Environment.getExternalStorageDirectory(), "so-texto").apply { mkdirs() }
        java.io.File(pasta, "nota.txt").writeText("x")
        app.getSharedPreferences("seletor_docs", Context.MODE_PRIVATE).edit().putString("ultimo:", "local:interna/so-texto").commit()
        val pedido = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).setType("image/*").setClass(app, DocumentPickerActivity::class.java)
        val c = Robolectric.buildActivity(DocumentPickerActivity::class.java, pedido).setup()
        val vista = { ScreenTestKit.texts(c.get().window.decorView) }
        assertTrue("${vista()}", waitFor { app.getString(R.string.dp_vazia) in vista() })
        java.io.File(pasta, "foto.png").writeText("x")
        val c2 = Robolectric.buildActivity(DocumentPickerActivity::class.java, pedido).setup()
        assertTrue(waitFor { "foto.png" in ScreenTestKit.texts(c2.get().window.decorView) })
        assertTrue(app.getString(R.string.dp_vazia) !in ScreenTestKit.texts(c2.get().window.decorView))
        c.pause().stop().destroy(); c2.pause().stop().destroy()
    }

    /** Vídeos da família: depois de assistir ao segundo, o foco continua nele. */
    @Test fun voltarDoVideoMantemOFocoNele() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val dir = br.paulo.tvlauncher.family.RecadoVideo.pasta(app)!!
        val lista = org.json.JSONArray()
        for ((i, quem) in listOf("Ana", "Bia", "Caio").withIndex()) {
            val nome = "v-2026122${i + 1}-101010-0a0b0c0d.mp4"
            java.io.File(dir, nome).writeText("x")
            lista.put(org.json.JSONObject().put("a", nome).put("q", quem).put("t", "").put("w", 1_798_000_000_000L - i).put("b", 1).put("v", true))
        }
        app.getSharedPreferences("familia_video", Context.MODE_PRIVATE).edit().putString("lista", lista.toString()).commit()
        val c = Robolectric.buildActivity(RecadoVideoActivity::class.java).setup()
        fun linha(quem: String) = runCatching { clickable(c.get().window.decorView, quem) }.getOrNull()
        assertTrue("${ScreenTestKit.texts(c.get().window.decorView)}", waitFor { linha("Bia") != null })
        val antes = linha("Bia")!!
        antes.requestFocus(); antes.performClick()
        c.pause().stop().restart().start().resume()
        assertTrue("a lista não se refez", waitFor { linha("Bia") != null && linha("Bia") !== antes })
        assertTrue("o foco saiu do vídeo", waitFor { linha("Bia")!!.isFocused })
        c.pause().stop().destroy()
    }

    /** "Vindo do Projectivy?": cada passo abre outra tela; na volta o foco fica no passo, não no primeiro. */
    @Test fun voltarDeUmPassoMantemOFocoNele() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val c = Robolectric.buildActivity(VindoDoProjectivyActivity::class.java).setup()
        val passo = { clickable(c.get().window.decorView, app.getString(R.string.vp_4)) }
        val antes = passo()
        assertTrue(antes.requestFocus())
        c.pause().stop().restart().start().resume()
        ShadowLooper.idleMainLooper()
        assertTrue("a tela não se refez", passo() !== antes)
        assertTrue("o foco voltou para o alto", passo().isFocused)
        c.pause().stop().destroy()
    }
}
