package br.paulo.tvlauncher.telas

import android.app.Activity
import android.widget.FrameLayout
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.SleepingIsland
import br.paulo.tvlauncher.screensaver.SleepingLook
import br.paulo.tvlauncher.weather.Forecast
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * O descanso "igual à ilha" (02/12/2026): cada um dos cinco jeitos ([SleepingLook.Island]) calmo (só a hora, a data e o
 * tempo) e com uma fila conhecida (campainha + música), girando uma vez. Fotos em app/build/telas/descanso-ilha-*.png.
 * Confere letra de pelo menos 18 sp, nada cortado e nada por cima de outra coisa, e que o tempo nunca sai da tela.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class SleepingIslandTelaTest {
    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun portugues() = andar("pt")

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = andar("en")

    @After fun limpar() { Forecast.dadosDeTeste = null }

    private fun andar(lingua: String) {
        val problemas = mutableListOf<String>()
        for (estilo in SleepingLook.Island.entries - SleepingLook.Island.CLASSIC) {
            Forecast.dadosDeTeste = ClimaTelaTest().previsao()
            val a = Robolectric.buildActivity(Activity::class.java).setup().get()
            android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
            SleepingLook.set(a, SleepingLook.KEY_ISLAND, estilo.name)
            val s = SleepingHome(a)
            a.setContentView(s.montar(), FrameLayout.LayoutParams(-1, -1))
            val il = s.ilhaNaTela
            assertTrue("$estilo: o descanso montou a ilha", il != null)
            // A previsão chega numa linha de fundo: espera o tempo aparecer (o "°" da temperatura).
            fun temTempo() = temTexto(a.window.decorView) { it.endsWith("°") }
            repeat(150) { if (!temTempo()) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) } }
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            val nome = estilo.name.lowercase()
            assertTrue("$estilo: calmo, o tempo está na tela", temTempo())
            problemas += MedirTela.medir(a, "ilha-$nome-calma", "descanso-ilha-$lingua-$nome-calma", 18f, cartao = true).filterNot { it.endsWith("nada tem o foco") }

            // Para os relógios do descanso (leitura das fontes a cada 20 s, rodízio a cada 6 s): daqui em diante a fila e o
            // rodízio são os do teste, sem a leitura real (vazia no Robolectric) apagar a fila no meio.
            s.soltar()
            il!!.fila(SleepingIsland.Leitura(BarraIlha.Estado(
                campainha = "${a.getString(br.paulo.tvlauncher.resources.R.string.casa_campainha)} · 22:38", campainhaHaMs = 30_000L,
                tocandoTitulo = SleepingIsland.tituloTocando("Hey Jude", "The Beatles"), tocando = true), null))
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            assertTrue("$estilo: com a fila, o tempo continua na tela", temTempo())
            assertTrue("$estilo: a campainha vem primeiro", il.textoNaVez.contains("22:38"))
            problemas += MedirTela.medir(a, "ilha-$nome-campainha", "descanso-ilha-$lingua-$nome-campainha", 18f, cartao = true).filterNot { it.endsWith("nada tem o foco") }
            il.girar()
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            assertEquals("$estilo: o rodízio passa para a música", "Hey Jude · The Beatles", il.textoNaVez)
            problemas += MedirTela.medir(a, "ilha-$nome-musica", "descanso-ilha-$lingua-$nome-musica", 18f, cartao = true).filterNot { it.endsWith("nada tem o foco") }
            // ↑ no controle volta a fila da ilha (antes girava a faixa do Clássico, fora da tela).
            s.mover(-1)
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            assertTrue("$estilo: ↑ volta para a campainha", il.textoNaVez.contains("22:38"))
            s.mover(1)

            // Caça r26: título longo + capa + contador "1/3" + chance de chuva. O evento é quem cede; o tempo fica inteiro.
            il.clima(null, "28°", "60%")
            val titulo = "Uma música com um título bem comprido que não acaba"
            val artista = "Uma banda de nome também bem comprido"
            il.fila(SleepingIsland.Leitura(BarraIlha.Estado(
                tocandoTitulo = SleepingIsland.tituloTocando(titulo, artista), tocando = true,
                aniversario = "Aniversário · Ana faz anos hoje", jogo = "Jogo · A × B · 21:30"),
                br.paulo.tvlauncher.TocandoAgoraTv.Pilula("x", titulo, artista, true,
                    br.paulo.tvlauncher.image.Images.create("teste/ilha", 64, 64, android.graphics.Bitmap.Config.ARGB_8888))))
            ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
            assertTrue("$estilo: a música longa está na vez", il.textoNaVez.startsWith(titulo))
            val chuva = acharTexto(a.window.decorView) { it.startsWith("☂") }
            assertTrue("$estilo: a chuva está na tela", chuva != null)
            val r = android.graphics.Rect()
            val visivel = chuva!!.getGlobalVisibleRect(r)
            val precisa = kotlin.math.ceil(chuva.paint.measureText(chuva.text.toString())).toInt()
            assertTrue("$estilo: a chuva inteira (${r.width()} de $precisa px)", visivel && r.width() >= precisa && chuva.width >= precisa)
            a.finish()
        }
        SleepingLook.set(Robolectric.buildActivity(Activity::class.java).get(), SleepingLook.KEY_ISLAND, SleepingLook.Island.CLASSIC.name)
        assertTrue("sem problema de tela: $problemas", problemas.isEmpty())
    }

    private fun acharTexto(v: android.view.View, ok: (String) -> Boolean): android.widget.TextView? {
        if (v.visibility != android.view.View.VISIBLE) return null
        if (v is android.widget.TextView && ok(v.text.toString().trim())) return v
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) acharTexto(v.getChildAt(i), ok)?.let { return it }
        return null
    }

    private fun temTexto(v: android.view.View, ok: (String) -> Boolean): Boolean {
        if (v.visibility != android.view.View.VISIBLE) return false
        if (v is android.widget.TextView && ok(v.text.toString().trim())) return true
        if (v is android.view.ViewGroup) for (i in 0 until v.childCount) if (temTexto(v.getChildAt(i), ok)) return true
        return false
    }
}
