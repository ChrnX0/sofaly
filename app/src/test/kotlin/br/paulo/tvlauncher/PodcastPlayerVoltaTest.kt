package br.paulo.tvlauncher

import android.content.Intent
import android.widget.TextView
import br.paulo.tvlauncher.listen.PodcastFeed
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * Voltar ao player de podcast depois que o som mudou com ele escondido (24/12/2026): escondida, a tela não ouve o serviço, e
 * na volta ela mostrava o episódio que já tinha acabado (ou o anterior da fila) com botões que não faziam nada.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class PodcastPlayerVoltaTest {
    private fun episodio(guid: String, titulo: String) = OuvirServico.EpisodioTocando("https://exemplo.invalid/feed.xml", "Café com Ciência", "",
        PodcastFeed.Episodio(guid, titulo, "", 1_763_000_000_000L, 46 * 60, "https://exemplo.invalid/$guid.mp3", "audio/mpeg", 0, "", false, 0, 0, emptyList(), ""))

    private fun campo(s: OuvirServico, valor: Any?) =
        OuvirServico::class.java.getDeclaredField("episodio").apply { isAccessible = true }.set(s, valor)

    private fun abrirEEsconder(s: OuvirServico): ActivityController<PodcastPlayerActivity> {
        val a = episodio("ep-a", "Os vulcões do Pacífico")
        campo(s, a)
        val c = Robolectric.buildActivity(PodcastPlayerActivity::class.java,
            Intent(RuntimeEnvironment.getApplication(), PodcastPlayerActivity::class.java).putExtra("ep", a.paraJson())).setup()
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        c.pause().stop()
        return c
    }

    private val servico = Robolectric.buildService(OuvirServico::class.java)
    @After fun depois() { servico.destroy() }

    private fun titulo(a: PodcastPlayerActivity) =
        (PodcastPlayerActivity::class.java.getDeclaredField("titulo").apply { isAccessible = true }.get(a) as TextView).text.toString()

    @Test fun acabouLaAtrasATelaSaiNaVolta() {
        val s = servico.create().get()
        val c = abrirEEsconder(s)
        campo(s, null)
        c.restart().start().resume()
        assertTrue("sem episódio a tela sai junto", c.get().isFinishing)
    }

    @Test fun trocouLaAtrasATelaMostraONovo() {
        val s = servico.create().get()
        val c = abrirEEsconder(s)
        campo(s, episodio("ep-b", "A física do café"))
        c.restart().start().resume()
        assertFalse(c.get().isFinishing)
        assertEquals("A física do café", titulo(c.get()))
    }
}
