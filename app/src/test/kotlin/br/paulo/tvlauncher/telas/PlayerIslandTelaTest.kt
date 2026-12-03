package br.paulo.tvlauncher.telas

import android.app.Activity
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.player.PlayerBar
import br.paulo.tvlauncher.player.PlayerIsland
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
 * A Ilha nos vídeos (03/12/2026): a pílula do alto aparece com a barra do player e some com ela; com a fila (campainha +
 * jogo) mostra o evento e gira. Fotos em app/build/telas/player-ilha-*.png. Letra de 18 sp ou mais, nada cortado, nada
 * por cima de outra coisa.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class PlayerIslandTelaTest {
    @Config(qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
    @Test fun portugues() = andar("pt")

    @Config(qualifiers = "en-w960dp-h540dp-land-television-xhdpi")
    @Test fun ingles() = andar("en")

    private fun andar(lingua: String) {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        android.provider.Settings.Global.putFloat(a.contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        val d = a.resources.displayMetrics.density
        fun dp(v: Int) = (v * d + 0.5f).toInt()
        val raiz = FrameLayout(a).apply { setBackgroundColor(Estilo.FUNDO) }
        val b = PlayerBar.montar(a, "")
        b.titulo.text = "Interestelar"; b.detalhe.text = "1:02:10 de 2:49:00 · termina às 23:40"; b.progresso.progress = 370
        b.raiz.visibility = View.GONE
        raiz.addView(b.raiz, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply {
            setMargins(dp(Estilo.MARGEM_LATERAL), 0, dp(Estilo.MARGEM_LATERAL), dp(Estilo.MARGEM_VERTICAL))
        })
        val ilha = PlayerIsland(a, lerFontes = false)
        raiz.addView(ilha.view, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(Estilo.MARGEM_VERTICAL) })
        a.setContentView(raiz, FrameLayout.LayoutParams(-1, -1))
        ilha.seguir(b.raiz)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals("barra escondida: a ilha não aparece sozinha por cima do filme", View.GONE, ilha.view.visibility)

        b.raiz.visibility = View.VISIBLE
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals("a barra apareceu: a ilha vem junto", View.VISIBLE, ilha.view.visibility)
        val problemas = mutableListOf<String>()
        problemas += MedirTela.medir(a, "player-ilha-hora", "player-ilha-$lingua-hora", 18f, cartao = true).filterNot { it.endsWith("nada tem o foco") }

        ilha.fila(PlayerIsland.filaDoPlayer(BarraIlha.Estado(
            campainha = "${a.getString(br.paulo.tvlauncher.resources.R.string.casa_campainha)} · 22:38", campainhaHaMs = 30_000L,
            tocandoTitulo = "Interestelar", tocando = true,
            jogo = "${a.getString(br.paulo.tvlauncher.resources.R.string.cpr_jogo)} · Brasil x Argentina 21:00",
        )))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertTrue("a campainha vem primeiro: ${ilha.textoNaVez}", ilha.textoNaVez.contains("22:38"))
        problemas += MedirTela.medir(a, "player-ilha-campainha", "player-ilha-$lingua-campainha", 18f, cartao = true).filterNot { it.endsWith("nada tem o foco") }
        ShadowLooper.idleMainLooper(BarraIlha.RODIZIO_MS + 100, TimeUnit.MILLISECONDS)
        assertTrue("o rodízio passa para o jogo: ${ilha.textoNaVez}", ilha.textoNaVez.contains("Brasil"))
        problemas += MedirTela.medir(a, "player-ilha-jogo", "player-ilha-$lingua-jogo", 18f, cartao = true).filterNot { it.endsWith("nada tem o foco") }

        b.raiz.visibility = View.GONE
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        assertEquals("a barra sumiu: a ilha some junto", View.GONE, ilha.view.visibility)
        ilha.soltar()
        assertTrue("sem problema de tela: $problemas", problemas.isEmpty())
    }
}
