package br.paulo.onetv.celular.fluxos

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.widget.TextView
import br.paulo.onetv.celular.AppsActivity
import br.paulo.onetv.celular.ControleActivity
import br.paulo.onetv.celular.EnviarActivity
import br.paulo.onetv.celular.Pareamento
import br.paulo.onetv.celular.TransmitirActivity
import br.paulo.onetv.celular.Tvs
import br.paulo.onetv.celular.TvsActivity
import org.junit.After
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
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/**
 * Caça de 04/12/2026: a TV desliga (ou sai da rede) com cada tela do celular aberta. Cada tela abre com a TV no ar, a TV
 * cai, a pessoa aperta tudo o que dá para apertar, gira o celular (a tela é recriada) e aperta de novo. Nada pode cair:
 * nem na thread da tela nem nas threads de rede (o Android mata o app inteiro com exceção sem dono em qualquer thread).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w411dp-h891dp-port-night-xxhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class TvCaiNoMeioTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private var tvFalsa: TvFalsa? = null
    private val quedas = CopyOnWriteArrayList<Throwable>()
    private var antes: Thread.UncaughtExceptionHandler? = null

    @Before fun preparar() {
        FakeKeystore.install()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        antes = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e -> quedas.add(RuntimeException("thread ${t.name}", e)) }
    }

    @After fun limpar() {
        Thread.setDefaultUncaughtExceptionHandler(antes)
        tvFalsa?.parar()
        CookieManager.getInstance().removeAllCookies(null)
    }

    private fun tvNoAr(): Pareamento.Tv {
        val f = TvFalsa().also { tvFalsa = it }
        f.responder("/api/estado", """{"logado":true,"aparelho":"Sala","naTela":"Tela inicial"}""")
        f.responder("/api/tela/tecla", """{"ok":true}""")
        f.responder("/api/apps", """{"apps":[{"pacote":"com.exemplo.video","nome":"Vídeo","abrivel":true,"oculto":false}]}""")
        f.responder("/api/cast/aparelhos", """{"aparelhos":[{"id":"q1","nome":"Quarto"}]}""")
        f.responder("/api/cast/estado", """{"situacao":"parada"}""")
        return Pareamento.Tv("Sala", "127.0.0.1", f.fp, "", "aaaa0001", "").also { Tvs.guardar(app, it) }
    }

    private fun esperar(ms: Long) {
        repeat((ms / 100).toInt()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
    }

    private fun clicaveis(v: View): List<View> {
        val aqui = if (v.isShown && v.isClickable && v.hasOnClickListeners()) listOf(v) else emptyList()
        return aqui + ((v as? ViewGroup)?.let { g -> (0 until g.childCount).flatMap { clicaveis(g.getChildAt(it)) } } ?: emptyList())
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** Aperta cada botão uma vez (sem abrir outra tela: o que ela abriria fica só no pedido). */
    private var apertados = 0

    private fun apertarTudo(a: Activity) {
        for (b in clicaveis(a.window.decorView)) {
            apertados++
            if (a.isFinishing) return
            runCatching { b.performClick() }.onFailure { quedas.add(RuntimeException("clique em ${textos(b)}", it)) }
            ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            while (shadowOf(a).nextStartedActivity != null) Unit
        }
    }

    private fun caiNoMeio(classe: Class<out Activity>, extras: Intent.() -> Unit = {}) {
        val tv = tvNoAr()
        val intent = Intent(app, classe).putExtra("chave", Pareamento.chave(tv)).apply(extras)
        val c = Robolectric.buildActivity(classe, intent).setup()
        esperar(1500)
        tvFalsa!!.parar()   // a TV desligou
        apertarTudo(c.get())
        esperar(2500)
        if (!c.get().isFinishing) {
            c.recreate()   // girou o celular
            esperar(1500)
            if (!c.get().isFinishing) { apertarTudo(c.get()); esperar(2500) }
        }
        if (!c.get().isDestroyed) c.pause().stop().destroy()
        esperar(500)
        assertTrue("${classe.simpleName}: apertou algum botão ($apertados)", apertados > 0)
        assertTrue("${classe.simpleName} com a TV caindo no meio: ${quedas.map { it.toString() + " <- " + it.cause }}", quedas.isEmpty())
    }

    @Test fun controle() = caiNoMeio(ControleActivity::class.java)
    @Test fun apps() = caiNoMeio(AppsActivity::class.java)
    @Test fun transmitir() = caiNoMeio(TransmitirActivity::class.java)
    @Test fun enviar() {
        // Um arquivo de verdade (a tela fecha sem arquivo): a TV cai no meio do envio.
        val arq = java.io.File(app.cacheDir, "foto-teste.jpg").apply { writeBytes(ByteArray(2048)) }
        caiNoMeio(EnviarActivity::class.java) {
            putParcelableArrayListExtra(EnviarActivity.EXTRA_ARQUIVOS, arrayListOf(android.net.Uri.fromFile(arq)))
        }
    }
    @Test fun listaDeTvs() = caiNoMeio(TvsActivity::class.java)
}
