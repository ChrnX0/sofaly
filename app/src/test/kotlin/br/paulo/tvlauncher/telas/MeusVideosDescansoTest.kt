package br.paulo.tvlauncher.telas

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.home.FundoMeu
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.VideosProtetor
import org.junit.After
import org.junit.Assert.assertEquals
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
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * "Meus vídeos no descanso", sem TV (checklist 27; 04/12/2026). O caminho de verdade, do envio até a tela:
 * - o vídeo chega como o painel manda (VideosProtetor.receber, a mesma função da rota do painel) e fica na lista;
 * - o descanso com o fundo "Fotos e vídeos passando" (BG_PHOTOS) põe esse vídeo no palco (FundoMeu com vídeo) e, um
 *   minuto depois (FotosProtetor.TROCA_MS), passa para o próximo vídeo da pessoa;
 * - com o fundo padrão ("Igual à tela inicial") não há palco: os vídeos não aparecem.
 * O vídeo é um MP4 de mentira (só o começo do arquivo); se o quadro aparece de verdade só se vê na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class MeusVideosDescansoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() { ChaveiroDeTeste.instalar(); AppContext.app = app }

    @After fun limpar() {
        VideosProtetor.listar(app).forEach { VideosProtetor.apagar(app, it.name) }
        SleepingHome.setBackground(app, SleepingHome.BG_HOME)
    }

    /** Um "MP4": 4 bytes de tamanho, "ftyp" e o resto. É o que o painel manda (o corpo do POST). */
    private fun enviar(nome: String): String? {
        val corpo = byteArrayOf(0, 0, 0, 0x18) + "ftypisom".toByteArray(Charsets.ISO_8859_1) + ByteArray(64)
        return VideosProtetor.receber(app, nome, corpo.size.toLong(), ByteArrayInputStream(corpo))
    }

    private fun arquivo(f: FundoMeu): File? = FundoMeu::class.java.getDeclaredField("arquivo").apply { isAccessible = true }.get(f) as File?

    private fun fundoMeu(v: View): FundoMeu? = when (v) {
        is FundoMeu -> v
        is ViewGroup -> (0 until v.childCount).firstNotNullOfOrNull { fundoMeu(v.getChildAt(it)) }
        else -> null
    }

    private fun andar(ms: Long, passo: Long = 100) {
        var t = 0L
        while (t < ms) { Thread.sleep(20); ShadowLooper.idleMainLooper(passo, TimeUnit.MILLISECONDS); t += passo }
    }

    private fun descanso(): Pair<Activity, SleepingHome> {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val s = SleepingHome(a)
        a.setContentView(s.montar(), FrameLayout.LayoutParams(-1, -1))
        return a to s
    }

    @Test fun oVideoEnviadoPassaNoDescanso() {
        assertNull(enviar("praia.mp4"))
        assertNull(enviar("serra.mp4"))
        assertEquals(listOf("praia.mp4", "serra.mp4"), VideosProtetor.listar(app).map { it.name })
        SleepingHome.setBackground(app, SleepingHome.BG_PHOTOS)
        assertEquals(SleepingHome.BG_PHOTOS, SleepingHome.background(app))

        val (a, s) = descanso()
        var palco: FundoMeu? = null
        repeat(100) { if (palco == null) { andar(100); palco = fundoMeu(a.window.decorView) } }
        assertNotNull("o descanso põe um vídeo da pessoa no palco", palco)
        val primeiro = palco!!
        assertTrue("é vídeo", primeiro.temVideo)
        val nome1 = arquivo(primeiro)!!.name
        assertTrue(nome1, nome1 in setOf("praia.mp4", "serra.mp4"))
        assertTrue("está na pasta dos vídeos do protetor", arquivo(primeiro)!!.parentFile == VideosProtetor.pasta(app))

        // Um minuto depois: o atual esmaece até o preto e entra o outro vídeo.
        andar(FotosProtetor.TROCA_MS + 3000, passo = 500)
        val segundo = fundoMeu(a.window.decorView)
        assertNotNull(segundo)
        assertTrue("o primeiro saiu da tela", segundo !== primeiro)
        assertEquals("o outro vídeo", setOf("praia.mp4", "serra.mp4") - nome1, setOf(arquivo(segundo!!)!!.name))
        s.soltar(); a.finish()
    }

    @Test fun comOFundoPadraoOsVideosNaoEntram() {
        assertNull(enviar("praia.mp4"))
        assertEquals(SleepingHome.BG_HOME, SleepingHome.background(app))
        val (a, s) = descanso()
        andar(3000)
        assertNull("sem palco no fundo igual à tela inicial", fundoMeu(a.window.decorView))
        s.soltar(); a.finish()
    }

    @Test fun oQueNaoEVideoNaoEntra() {
        val texto = "isto nao e video nenhum".toByteArray()
        assertEquals("o arquivo não parece ser um vídeo desse formato",
            VideosProtetor.receber(app, "falso.mp4", texto.size.toLong(), ByteArrayInputStream(texto)))
        assertTrue(VideosProtetor.listar(app).isEmpty())
    }
}
