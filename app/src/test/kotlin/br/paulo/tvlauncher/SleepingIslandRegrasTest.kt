package br.paulo.tvlauncher

import android.app.Activity
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextClock
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingClock
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingIsland
import br.paulo.tvlauncher.screensaver.SleepingIslandLayout
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.settings.ClockStyle
import br.paulo.tvlauncher.settings.Extras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * O descanso "igual à ilha" contra os defeitos da caça r26: a hora segue o 12/24 h do dono, o que chega (campainha) vai
 * para a tela na hora, ↑/↓ andam a fila nos dois sentidos, e o relógio do Clássico fora da janela não acorda a thread da
 * tela. O resto (preencher que para na ilha, linhas do Clássico escondidas nas Configurações) é conferido no código.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SleepingIslandRegrasTest {
    private lateinit var tela: Activity

    @Before fun preparar() {
        tela = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    private fun ilha(estilo: SleepingLook.Island = SleepingLook.Island.CORNER) =
        SleepingIslandLayout(tela, estilo, Typeface.DEFAULT, Typeface.DEFAULT, false)

    private fun relogios(v: View): List<TextClock> = when (v) {
        is TextClock -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { relogios(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** O formato da hora grande (o TextClock que não é a data). */
    private fun formatoDaHora(il: SleepingIslandLayout): Pair<String, String> {
        val data = tela.getString(br.paulo.tvlauncher.resources.R.string.fmt_data_longa)
        val h = relogios(il.view).single { it.format12Hour.toString() != data }
        return h.format12Hour.toString() to h.format24Hour.toString()
    }

    @Test fun horaSegueAEscolhaDoDonoNaoSoOAndroid() {
        android.provider.Settings.System.putString(tela.contentResolver, android.provider.Settings.System.TIME_12_24, "24")
        Extras.definirNumero(tela, ClockStyle.KEY_FORMAT, ClockStyle.Format.H12.ordinal)
        for (e in SleepingLook.Island.entries - SleepingLook.Island.CLASSIC)
            assertEquals("$e: 12 h escolhido com o Android em 24 h", "h:mm" to "h:mm", formatoDaHora(ilha(e)))
        android.provider.Settings.System.putString(tela.contentResolver, android.provider.Settings.System.TIME_12_24, "12")
        Extras.definirNumero(tela, ClockStyle.KEY_FORMAT, ClockStyle.Format.H24.ordinal)
        assertEquals("H:mm" to "H:mm", formatoDaHora(ilha()))
    }

    private fun leitura(campainha: Boolean) = SleepingIsland.Leitura(BarraIlha.Estado(
        campainha = if (campainha) "Campainha · 22:38" else null, campainhaHaMs = if (campainha) 10_000L else null,
        aniversario = "Aniversário · Ana faz anos hoje", jogo = "Jogo · A × B · 21:30"))

    @Test fun oQueChegaVaiParaATelaNaHora() {
        val il = ilha()
        assertFalse("a primeira leitura não é chegada", il.fila(leitura(false)))
        assertTrue(il.textoNaVez.startsWith("Aniversário"))
        // Com o aniversário na tela, a campainha não espera o rodízio passar por ele e pelo jogo.
        assertTrue("a campainha chegou", il.fila(leitura(true)))
        assertEquals("Campainha · 22:38", il.textoNaVez)
        // A mesma fila de novo: nada chegou e o que está na tela fica.
        assertFalse(il.fila(leitura(true)))
        assertEquals("Campainha · 22:38", il.textoNaVez)
    }

    @Test fun oQueChegaNaIlhaParadaTambemEChegada() {
        val il = ilha()
        assertFalse(il.fila(SleepingIsland.Leitura(BarraIlha.Estado())))
        // Nada na fila e depois a campainha: o rodízio recomeça dela (antes, fila vazia contava como primeira leitura).
        assertTrue("a campainha chegou na ilha parada", il.fila(leitura(true)))
        assertEquals("Campainha · 22:38", il.textoNaVez)
    }

    @Test fun setasAndamAFilaNosDoisSentidos() {
        val il = ilha()
        il.fila(leitura(true))
        assertEquals("Campainha · 22:38", il.textoNaVez)
        il.girar(-1)
        assertTrue("↑ volta para o último", il.textoNaVez.startsWith("Jogo"))
        il.girar(1)
        assertEquals("Campainha · 22:38", il.textoNaVez)
    }

    /** Daqui a quantos ms a thread da tela acorda (null = nada agendado). Outras peças do Robolectric agendam de minuto em minuto. */
    private fun proximaTarefaEm(): Long? {
        val t = shadowOf(android.os.Looper.getMainLooper()).nextScheduledTaskTime
        return if (t == Duration.ZERO) null else t.toMillis() - android.os.SystemClock.uptimeMillis()
    }

    @Test fun relogioForaDaJanelaNaoAcordaATela() {
        // O app agenda UMA vez o que sobe depois do 1º quadro da HOME (LauncherApp.ADIAR_MS, sem HOME aqui): passa dele antes de medir.
        ShadowLooper.idleMainLooper(LauncherApp.ADIAR_MS, TimeUnit.MILLISECONDS)
        // Os que se desenham sozinhos: Anel e Respira a cada 500 ms, FioMinuto a cada 1 s (eram 66/100/250 ms até 03/12/2026).
        val andam = setOf(SleepingLook.Clock.RING, SleepingLook.Clock.SPLIT, SleepingLook.Clock.MINUTE)
        for (estilo in SleepingLook.Clock.entries) {
            val r = SleepingClock(tela, estilo, Typeface.DEFAULT, Typeface.DEFAULT, true)
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            val fora = proximaTarefaEm()
            assertTrue("$estilo: montado e fora da janela, nada a cada fração de segundo ($fora ms)", fora == null || fora > 1_000L)
            // Na janela, os que andam andam; fora de novo, param.
            val caixa = FrameLayout(tela)
            caixa.addView(r.relogio); r.extra?.let { caixa.addView(it) }
            tela.setContentView(caixa)
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            if (estilo in andam) assertTrue("$estilo: na janela, anda", (proximaTarefaEm() ?: Long.MAX_VALUE) <= 1_000L)
            tela.setContentView(View(tela))
            ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
            val saiu = proximaTarefaEm()
            assertTrue("$estilo: saiu da janela, parou ($saiu ms)", saiu == null || saiu > 1_000L)
            r.parar()
        }
    }

    @Test fun naIlhaOPreencherParaEAsLinhasDoClassicoSomem() {
        val home = CodeSource.file("SleepingHome.kt").readText() + CodeSource.file("SleepingFill.kt").readText()
        assertTrue("o preencher para depois do tempo da ilha", "if (ilha != null) return" in home)
        assertTrue("↑/↓ giram a ilha", "il.girar(passoFaixa)" in home)
        assertTrue("a faixa relê na virada do dia", "msAteMeiaNoite(" in home)
        val cfg = CodeSource.file("ConfigPowerTab.kt").readText()
        assertTrue("as linhas só do Clássico somem com a ilha", "soClassico" in cfg && "SleepingLook.Island.CLASSIC" in cfg)
    }

    /**
     * Caça r29: a opção do descanso ("Tocando agora no descanso", SleepingHome.nowPlaying) decide a música em todos os jeitos,
     * não só no Clássico. Antes a ilha lia o paraIlha: a rádio aparecia com a opção desligada (e Spotify/YouTube Music só
     * com a chave da pílula da HOME). Aqui a rádio nossa (o arquivo do ":player" e o processo dele vivo) faz o papel da
     * música, que é a única que o Robolectric consegue tocar.
     */
    @Test fun nossaRadioSempreNaIlhaDoDescanso() {
        val app = tela.applicationContext
        val am = app.getSystemService(android.app.ActivityManager::class.java)
        shadowOf(am).setProcesses(listOf(android.app.ActivityManager.RunningAppProcessInfo(app.packageName + ":player", 4242, null)))
        br.paulo.tvlauncher.listen.OuvirEstado.gravar(app, br.paulo.tvlauncher.listen.OuvirEstado.Estado(
            "radio", "x", "Rádio X", "Hey Jude", true, 4242, android.os.SystemClock.elapsedRealtime()))
        try {
            SleepingHome.setNowPlaying(app, false)
            assertTrue("opção do descanso desligada: a nossa rádio continua na ilha, como antes",
                SleepingIsland.ler(app).estado.tocandoTitulo.orEmpty().contains("Rádio X"))
            SleepingHome.setNowPlaying(app, true)
            assertTrue("opção ligada: a música entra na fila", SleepingIsland.ler(app).estado.tocandoTitulo.orEmpty().contains("Rádio X"))
            assertEquals("o player não pergunta", null, SleepingIsland.ler(app, comMidia = false).estado.tocandoTitulo)
        } finally {
            br.paulo.tvlauncher.listen.OuvirEstado.gravar(app, null)
            SleepingHome.setNowPlaying(app, false)
        }
    }

    /** Caça r29: a linha da opção fica à vista nos jeitos da ilha (antes sumia com as linhas só do Clássico). */
    @Test fun linhaTocandoAgoraFicaNaIlha() {
        val cfg = CodeSource.file("ConfigPowerTab.kt").readText()
        val lista = cfg.lineSequence().first { "val soClassico" in it }
        assertFalse("\"Tocando agora\" não é só do Clássico: $lista", "linhaTocando" in lista)
        assertFalse("ninguém soma a linha depois", "soClassico += linhaTocando" in cfg)
    }

    /**
     * Caça r29: a capa da música não existe no descanso (a leitura nunca a trouxe; o lugar dela ficava sempre vazio na TV e
     * só o teste de tela a desenhava). Sem caminho morto: nada de imagem no desenho da ilha nem leitor só para ela.
     */
    @Test fun ilhaDoDescansoSemCapa() {
        val layout = CodeSource.file("SleepingIslandLayout.kt").readText()
        assertFalse("setImageBitmap" in layout)
        assertFalse("ImageView" in layout)
        assertFalse("fun paraIlha(" in CodeSource.file("TocandoAgoraTv.kt").readText())
    }
}
