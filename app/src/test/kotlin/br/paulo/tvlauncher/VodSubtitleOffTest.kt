package br.paulo.tvlauncher

import android.content.Intent
import android.view.View
import android.widget.TextView
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import br.paulo.tvlauncher.player.LegendaBaixar
import br.paulo.tvlauncher.player.LegendaExterna
import br.paulo.tvlauncher.player.LegendaTraduzida
import br.paulo.tvlauncher.player.SubtitleEngine
import br.paulo.tvlauncher.player.SubtitleEngineProvider
import br.paulo.tvlauncher.player.SubtitleEngines
import br.paulo.tvlauncher.player.TraducaoLegenda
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * O que a pessoa escolhe no filme fica (rodada final, 24/12/2026): "Legenda desligada" não é desfeita pela tradução que
 * ainda corria; velocidade e legenda voltam quando o player é refeito (antes só em série); e o aviso da transmissão some.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class VodSubtitleOffTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val motorDeAntes = motor().get(SubtitleEngines)
    private fun motor() = SubtitleEngines::class.java.getDeclaredField("cached").apply { isAccessible = true }

    @Before fun app() { AppContext.app = ctx }
    @After fun limpa() { motor().set(SubtitleEngines, motorDeAntes) }

    private fun abrir(): VodActivity {
        val i = Intent(ctx, VodActivity::class.java).putExtra("url", "http://127.0.0.1:9/videos/ferias.mkv").putExtra("titulo", "Férias")
        val a = Robolectric.buildActivity(VodActivity::class.java, i).setup().get()
        esperar("player") { campo<ExoPlayer?>(a, "player") != null }
        return a
    }
    private fun f(nome: String) = VodActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }
    @Suppress("UNCHECKED_CAST") private fun <T> campo(a: VodActivity, nome: String) = f(nome).get(a) as T
    private fun chamar(classe: String, nome: String, vararg args: Any?) = Class.forName("br.paulo.tvlauncher.player.$classe")
        .declaredMethods.first { it.name == nome && it.parameterTypes.size == args.size }.apply { isAccessible = true }.invoke(null, *args)
    private fun andar(ms: Long) = ShadowLooper.idleMainLooper(ms, TimeUnit.MILLISECONDS)
    private fun esperar(oque: String, pronto: () -> Boolean) {
        val ate = System.currentTimeMillis() + 15_000
        while (!pronto()) { assertTrue("não aconteceu: $oque", System.currentTimeMillis() < ate); Thread.sleep(20); andar(20) }
    }

    @Test fun legendaDesligadaNaoVoltaComORestoDaTraducao() {
        val traduzindo = CountDownLatch(1); val soltar = CountDownLatch(1)
        motor().set(SubtitleEngines, object : SubtitleEngineProvider {
            override fun supports(languageTag: String) = true
            override fun open(context: android.content.Context, from: String, to: String) = object : SubtitleEngine {
                override fun prepare(timeoutSeconds: Long) {}
                override fun translate(text: String, timeoutSeconds: Long): String {
                    if ("later" in text) { traduzindo.countDown(); soltar.await(15, TimeUnit.SECONDS) }
                    return "pt:$text"
                }
                override fun close() {}
            }
        })
        val a = abrir()
        val k = campo<String>(a, "chave")
        // A 2ª fala está depois dos 10 min do 1º bloco: a tradução ainda corre quando a primeira já está na tela.
        LegendaBaixar.gravarTraduzida(ctx, "$k~${TraducaoLegenda.ORIGEM}",
            "1\n00:00:01,000 --> 00:00:03,000\nHello there\n\n2\n00:50:00,000 --> 00:50:03,000\nSee you later\n\n")
        val t = thread { chamar("VodSkipAndSyncKt", "traduzirLegenda", a, k, null, LegendaExterna.Busca("Férias"), 0L) }
        esperar("a 1ª parte da tradução") { campo<java.io.File?>(a, "legendaArquivo") != null }
        assertTrue(traduzindo.await(10, TimeUnit.SECONDS))
        chamar("VodMenusKt", "desligarLegenda", a)
        soltar.countDown(); t.join(10_000)
        esperar("a legenda guardada sair") { LegendaBaixar.guardada(ctx, k) == null }
        andar(500)
        assertNull("a legenda voltou sozinha", campo<java.io.File?>(a, "legendaArquivo"))
        assertFalse("a próxima abertura traduziria de novo", LegendaTraduzida.pelaMetade(ctx, k))
    }

    @Test fun noFilmeAVelocidadeVoltaQuandoOPlayerERefeito() {
        val a = abrir()
        val lembrar: (br.paulo.tvlauncher.player.MemoriaSerie.Escolha) -> br.paulo.tvlauncher.player.MemoriaSerie.Escolha = { it.copy(velocidade = 1.5f) }
        chamar("VodTechPanelKt", "lembrarSerie", a, lembrar)
        VodActivity::class.java.declaredMethods.first { it.name.startsWith("refazerPlayer") }.apply { isAccessible = true }.invoke(a)
        val p = campo<ExoPlayer?>(a, "player")
        assertNotNull(p)
        chamar("VodTechPanelKt", "aplicarMemoriaSerie", a, p, Tracks.EMPTY)   // o que o player chama quando as faixas chegam
        assertEquals(1.5f, p!!.playbackParameters.speed, 0f)
        // E não vai para o disco: a memória guardada é por série.
        assertTrue(br.paulo.tvlauncher.player.MemoriaSerieTv.ler(ctx, campo(a, "chaveIdioma")) == null)
    }

    @Test fun oAvisoDaTransmissaoSome() {
        val a = abrir()
        campo<ExoPlayer>(a, "player").stop()   // nada de "tentando de novo" por cima: aqui só o aviso da transmissão
        f("cortina").set(a, null)
        chamar("VodCastKt", "transmitirParaTv", a)
        val aviso = campo<TextView>(a, "aviso")
        val texto = a.getString(br.paulo.tvlauncher.resources.R.string.cast_nao_da)
        esperar("o aviso") { aviso.text.toString() == texto && aviso.visibility == View.VISIBLE }
        andar(7_000)
        assertTrue("o aviso ficou em cima do filme", aviso.visibility == View.GONE || aviso.text.toString() != texto)
    }
}
