package br.paulo.tvlauncher.telas

import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.family.LocalProfileStore
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * "Quem está vendo?" (checklist 525, 04/12/2026), sem TV: na HOME de verdade, com a chave ligada e dois perfis, a TV que
 * dormiu 1 h ou mais pergunta quem está vendo logo ao acordar, e escolher troca o perfil. Desligada, com
 * cochilo curto ou com um perfil só, não pergunta.
 * Ligada de fábrica (só pergunta com 2 perfis ou mais).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class QuemEstaVendoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() {
        Extras.prefs(app).edit().clear().commit()
        for (id in LocalProfileStore.list(app)) LocalProfileStore.remove(app, id)
    }

    private fun home(): MainActivity {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        return a
    }

    /** A TV apaga, dorme [dormiu] e acende de novo com a HOME na frente; espera a pergunta (sai 1,5 s depois). */
    private fun dormirEAcordar(dormiu: Duration) {
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF)); ShadowLooper.idleMainLooper()
        ShadowSystemClock.advanceBy(dormiu)
        app.sendBroadcast(Intent(Intent.ACTION_SCREEN_ON))
        // A pergunta sai 1,5 s depois de o aviso de tela acesa chegar à HOME, e esse aviso nem sempre chega no começo do
        // idle: na CI (#1420 e #1438, 04/12/2026) chegou ~1 s depois, e 2 s de espera deixavam a pergunta a 0,5 s de sair
        // (acendeu=3721360, agora=3722380). Espera 4 s em passos, com folga para os avisos atrasados; a janela da
        // pergunta é de 5 min, então os testes que esperam "não pergunta" não mudam.
        repeat(8) { Thread.sleep(20); ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS) }
    }

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun clicar(v: View, texto: String): Boolean = when {
        v is TextView && v.text.toString().startsWith(texto) -> {
            var alvo: View? = v
            while (alvo != null && !alvo.isClickable) alvo = alvo.parent as? View
            (alvo ?: v).performClick(); true
        }
        v is ViewGroup -> (0 until v.childCount).any { clicar(v.getChildAt(it), texto) }
        else -> false
    }

    private fun doisPerfis(): Pair<String, String> =
        LocalProfileStore.add(app, "Ana")!! to LocalProfileStore.add(app, "Bia")!!

    @Test fun ligadaDeFabricaPerguntaDepoisDeDormirUmaHoraEEscolherTroca() {
        assertTrue("ligada de fábrica", CruzOnda3.ligado(app, CruzOnda3.CHAVE_QUEM))
        val (ana, bia) = doisPerfis()
        Perfil.definirAtiva(app, ana)
        val a = home()
        dormirEAcordar(Duration.ofMinutes(61))
        // A pergunta sai 1,5 s depois do SCREEN_ON. Na CI o aviso às vezes chega à HOME já dentro dos 2 s de fila (#1447,
        // 04/12/2026: agora - acendeu = 1020 ms, todos os freios abertos, a tarefa ainda não tinha rodado): anda a fila
        // até a janela abrir, com teto de tempo real.
        val ateMenu = System.currentTimeMillis() + 10_000
        while (a.menuAberto == null && System.currentTimeMillis() < ateMenu) ShadowLooper.idleMainLooper(250, TimeUnit.MILLISECONDS)
        val d = a.menuAberto
        // A mensagem diz qual freio de talvezPerguntarQuemVe barrou (HOME recriada, fora da frente, perfis...).
        assertNotNull("a pergunta abriu: frente=${a.homeNaFrente} destruida=${a.isDestroyed} dormiu=${a.ambienteEstado.dormiuMs} acendeu=${a.ambienteEstado.acendeuEm} agora=${android.os.SystemClock.elapsedRealtime()} perguntou=${a.ambienteEstado.perguntouNestaVez} perfis=${Perfil.perfis(a).size} quem=${CruzOnda3.ligado(app, CruzOnda3.CHAVE_QUEM)} visita=${br.paulo.tvlauncher.family.ModoVisita.ativo(a)}", d)
        assertTrue(d!!.isShowing)
        val t = textos(d.window!!.decorView)
        assertTrue("título: $t", app.getString(br.paulo.tvlauncher.resources.R.string.cruz_quem_titulo) in t)
        assertTrue("os dois perfis: $t", t.any { it.startsWith("Ana") } && t.any { it.startsWith("Bia") })
        assertTrue(clicar(d.window!!.decorView, "Bia"))
        // A troca grava no fundo (Fundo.rodar "perfil-trocar"): espera em tempo real, não só a fila da tela. Com 1 s de
        // fila o CI às vezes olhava antes da gravação (#1384, 04/12/2026: "p-ana" no lugar de "p-bia").
        val ate = System.currentTimeMillis() + 15_000
        while (Perfil.ativa(app) != bia && System.currentTimeMillis() < ate) { Thread.sleep(50); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
        assertEquals("escolher troca o perfil", bia, Perfil.ativa(app))
    }

    @Test fun desligadaNaoPergunta() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_QUEM, 0)
        doisPerfis()
        val a = home()
        dormirEAcordar(Duration.ofMinutes(61))
        assertFalse(a.menuAberto?.isShowing == true)
    }

    @Test fun cochiloCurtoNaoPergunta() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_QUEM, 1)
        doisPerfis()
        val a = home()
        dormirEAcordar(Duration.ofMinutes(10))
        assertFalse("desligar e ligar logo não pergunta", a.menuAberto?.isShowing == true)
    }

    @Test fun umPerfilSoNaoPergunta() {
        Extras.definirNumero(app, CruzOnda3.CHAVE_QUEM, 1)
        LocalProfileStore.add(app, "Ana")
        val a = home()
        dormirEAcordar(Duration.ofMinutes(61))
        assertFalse(a.menuAberto?.isShowing == true)
    }
}
