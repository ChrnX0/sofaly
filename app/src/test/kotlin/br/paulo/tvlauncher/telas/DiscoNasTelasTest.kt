package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * O vigia do DiscoNaTelaTest ([VigiaDisco]) nas outras telas do caminho quente (04/12/2026): player (TV ao vivo, com a
 * lista falsa do DadosDeTeste), navegador, Configurações (abas 0 a 7, com dados) e painel rápido. Cada uma abre, anda
 * com as setas e volta de uma pausa; disco ou rede pedidos pelo nosso código na thread da tela fazem o teste falhar,
 * salvo [VigiaDisco.PERMITIDOS].
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class DiscoNasTelasTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { VigiaDisco.desligar(); DadosDeTeste.limpar(); Extras.prefs(app).edit().clear().commit() }

    private fun esperar(ms: Long) = repeat((ms / 200).toInt()) { Thread.sleep(50); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }

    private fun tecla(a: Activity, k: Int) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        ShadowLooper.idleMainLooper(300, TimeUnit.MILLISECONDS)
    }

    /** Abre [cls], anda e volta de uma pausa com o vigia ligado; devolve o que não é permitido, por fase. */
    private fun vigiar(cls: Class<out Activity>, dados: Boolean, extras: (Intent) -> Unit = {}): String {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        if (dados) DadosDeTeste.preparar(app, cls.simpleName, "pt")
        val v = VigiaDisco.ligar()
        val c = Robolectric.buildActivity(cls, Intent(app, cls).also(extras)).setup()
        esperar(3000)
        val abrir = v.colher()
        val a = c.get()
        listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_LEFT).forEach { tecla(a, it) }
        esperar(1000)
        val andar = v.colher()
        c.pause(); ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS); c.resume(); esperar(1000)
        val voltar = v.colher()
        val commits = HashMap(v.commits)
        VigiaDisco.desligar()
        runCatching { c.pause().stop().destroy() }
        return listOf("abrir" to abrir, "setas" to andar, "voltar" to voltar, "commit() de preferências" to commits)
            .map { (f, m) -> f to VigiaDisco.naoPermitidos(m) }.filter { it.second.isNotEmpty() }
            .joinToString("\n") { (f, m) -> "${cls.simpleName} $f:\n" + VigiaDisco.relato(m) }
    }

    private fun confere(r: String) = assertTrue("Disco/rede na thread da tela:\n$r", r.isEmpty())

    @Test fun player() = confere(vigiar(br.paulo.tvlauncher.PlayerActivity::class.java, dados = true))
    @Test fun navegador() = confere(vigiar(br.paulo.tvlauncher.BrowserActivity::class.java, dados = false))
    @Test fun painelRapido() = confere(vigiar(br.paulo.tvlauncher.PainelRapidoActivity::class.java, dados = true))
    @Test fun configuracoes() = confere((0..7).map { aba ->
        vigiar(br.paulo.tvlauncher.ConfigLauncherActivity::class.java, dados = true) {
            it.putExtra(br.paulo.tvlauncher.ConfigLauncherActivity.EXTRA_ABA, aba)
        }.let { if (it.isEmpty()) it else "aba $aba: $it" }
    }.filter { it.isNotEmpty() }.joinToString("\n"))
}
