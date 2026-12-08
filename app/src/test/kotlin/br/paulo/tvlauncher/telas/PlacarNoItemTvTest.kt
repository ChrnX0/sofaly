package br.paulo.tvlauncher.telas

import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.LembretesTv
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.alarm.Lembretes
import br.paulo.tvlauncher.home.atualizarCruz
import br.paulo.tvlauncher.atualizarPilulasCartoes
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
import java.util.concurrent.TimeUnit

/**
 * "Próximo jogo do seu time no item TV da tela inicial" (checklist 270/534, 04/12/2026), sem TV: com o "Meu time" e um
 * jogo lembrado nas próximas horas, a HOME de verdade põe "Seu time: A × B · hora" na linha do item TV, logo depois
 * do canal. Com o cartão de placar desligado, a linha não aparece.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class PlacarNoItemTvTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() {
        Extras.prefs(app).edit().clear().commit()
        LembretesTv.editar(app) { emptyList() }
    }

    private fun prepararJogo() {
        Extras.definirTexto(app, LembretesTv.CHAVE_PALAVRAS, "Flamengo")
        val inicio = System.currentTimeMillis() + 2 * 3_600_000L
        LembretesTv.editar(app) {
            listOf(Lembretes.Lembrete("c1", "Esporte Ao Vivo", "Futebol: Flamengo x Palmeiras", inicio, inicio + 7_200_000L,
                palavra = "Flamengo"))
        }
    }

    /** Abre a HOME, finge que há lista de TV (o item TV aparece) e roda a leitura dos cartões; devolve a linha do item TV. */
    private fun linhaDoItemTv(): Pair<MainActivity, String?> {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        fun esperar() = repeat(6) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        esperar()
        a.continuarCruz.temTv = true
        a.atualizarPilulasCartoes()
        repeat(30) { if (a.extrasCruz.jogo == null) esperar() }
        a.atualizarCruz(); esperar()
        val item = a.cruz?.categorias()?.flatMap { it.itens }?.firstOrNull { it.id == "tv" }
        assertNotNull("item TV na cruz", item)
        return a to item!!.sub
    }

    @Test fun jogoDoSeuTimeNaLinhaDoItemTv() {
        assertEquals(true, Extras.ligado(app, Extras.Chave.CARTAO_PLACAR))   // ligado de fábrica
        prepararJogo()
        val (a, linha) = linhaDoItemTv()
        assertEquals("Flamengo × Palmeiras", a.extrasCruz.jogo?.substringBefore(" · "))
        assertTrue("linha do item TV: $linha", linha?.contains("Seu time: Flamengo × Palmeiras · ") == true)
    }

    @Test fun cartaoDesligadoNaoMostra() {
        Extras.prefs(app).edit().putBoolean(Extras.Chave.CARTAO_PLACAR.name, false).commit()
        prepararJogo()
        val (a, linha) = linhaDoItemTv()
        assertEquals(null, a.extrasCruz.jogo)
        assertFalse("linha do item TV: $linha", linha?.contains("Seu time") == true)
    }
}
