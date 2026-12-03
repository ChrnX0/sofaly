package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.network.CasaHA
import br.paulo.tvlauncher.player.PlayerIsland
import br.paulo.tvlauncher.screensaver.SleepingIsland
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * A Ilha no véu do rádio (caça r31): o véu fica a noite toda, então a fila da casa é relida enquanto ele aparece (a
 * campainha some depois dos 3 min, o que chegou depois aparece), e a campainha chega ao ":player" pelo arquivo.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PlayerIslandRelerTest {
    /** Espera a leitura (Fundo, fora da thread da tela) voltar para a thread da tela. */
    private fun esperar(cond: () -> Boolean) {
        repeat(200) { if (cond()) return; Thread.sleep(10); ShadowLooper.idleMainLooper() }
    }

    @Test fun releAFilaEnquantoAparece() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val leituras = AtomicInteger()
        // 1ª leitura: campainha agora; depois a janela dela passou (só o jogo fica).
        val ilha = PlayerIsland(a, fonte = {
            if (leituras.incrementAndGet() == 1) BarraIlha.Estado(campainha = "Campainha · 22:38", campainhaHaMs = 0L)
            else BarraIlha.Estado(jogo = "Jogo · Brasil x Argentina 21:00")
        })
        val veu = View(a).apply { visibility = View.GONE }
        a.setContentView(FrameLayout(a).apply { addView(veu); addView(ilha.view) })
        ilha.seguir(veu)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)

        veu.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        esperar { ilha.textoNaVez.isNotEmpty() }
        assertTrue("a campainha aparece: ${ilha.textoNaVez}", ilha.textoNaVez.contains("22:38"))

        ShadowLooper.idleMainLooper(PlayerIsland.RELER_MS, TimeUnit.MILLISECONDS)
        esperar { ilha.textoNaVez.contains("Brasil") }
        assertTrue("relida com o véu ainda à vista: ${ilha.textoNaVez}", ilha.textoNaVez.contains("Brasil"))

        veu.visibility = View.GONE
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val n = leituras.get()
        ShadowLooper.idleMainLooper(PlayerIsland.RELER_MS * 3, TimeUnit.MILLISECONDS)
        Thread.sleep(50); ShadowLooper.idleMainLooper()
        assertEquals("escondida, não lê mais", n, leituras.get())
        ilha.soltar()
    }

    /** O vigia da campainha roda no processo principal; o ":player" só vê o arquivo (o campo em memória lá é 0). */
    @Test fun campainhaChegaAoPlayerPeloArquivo() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val agora = System.currentTimeMillis()
        File(a.noBackupFilesDir, CasaHA.ARQUIVO_CAMPAINHA).writeText((agora - 30_000L).toString())
        assertEquals(agora - 30_000L, CasaHA.campainhaEm(a))
        val e = SleepingIsland.ler(a, agora, comMidia = false).estado
        assertNotNull("a ilha do :player mostra a campainha", e.campainha)
        assertEquals(30_000L, e.campainhaHaMs)

        CasaHA.marcarCampainha(a, agora + 1_000L)
        assertEquals("o vigia grava o arquivo", (agora + 1_000L).toString(), File(a.noBackupFilesDir, CasaHA.ARQUIVO_CAMPAINHA).readText())

        File(a.noBackupFilesDir, CasaHA.ARQUIVO_CAMPAINHA).delete()
        assertEquals("sem arquivo vale a memória", agora + 1_000L, CasaHA.campainhaEm(a))
    }

    @Test fun semCampainhaNada() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        File(a.noBackupFilesDir, CasaHA.ARQUIVO_CAMPAINHA).delete()
        if (CasaHA.campainhaEm == 0L) assertNull(SleepingIsland.ler(a, comMidia = false).estado.campainha)
    }
}
