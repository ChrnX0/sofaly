package br.paulo.tvlauncher

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import br.paulo.tvlauncher.home.BarraIlha
import br.paulo.tvlauncher.player.PlayerIsland
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Tela parada não redesenha (03/12/2026). O TextView do Android pede layout e quadro novos a cada `text = ...`, mesmo com
 * a mesma string; os relógios dos players (podcast a cada 500 ms, barra do filme pausado a cada 1 s) e a releitura da
 * ilha do player reescreviam o mesmo texto e a TV redesenhava sem nada mudar.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class TextIfChangedTest {
    private val tela = Robolectric.buildActivity(Activity::class.java).setup().get()

    /** Mede, posiciona e desenha: depois disto a view está limpa (sem layout nem desenho pendente). */
    private fun desenhar(v: View) {
        v.measure(View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY))
        v.layout(0, 0, 600, 80)
        v.draw(Canvas(Bitmap.createBitmap(600, 80, Bitmap.Config.ARGB_8888)))
    }
    private fun suja(v: View) = v.isDirty || v.isLayoutRequested

    @Test fun oAndroidRedesenhaComOMesmoTexto() {
        val t = TextView(tela).apply { layoutParams = android.view.ViewGroup.LayoutParams(600, 80); text = "23:10 / 46:00" }
        desenhar(t)
        assertFalse("limpa depois de desenhar", suja(t))
        t.text = "23:10 / 46:00"
        assertTrue("o motivo deste arquivo: a mesma string já suja a view", suja(t))
    }

    @Test fun mesmoTextoNaoSuja() {
        val t = TextView(tela).apply { layoutParams = android.view.ViewGroup.LayoutParams(600, 80); text = "23:10 / 46:00" }
        desenhar(t)
        t.setTextIfChanged("23:10 / 46:00")
        assertFalse("mesmo texto: nada a redesenhar", suja(t))
        t.setTextIfChanged("23:11 / 46:00")
        assertTrue("texto novo: redesenha", suja(t))
        assertEquals("23:11 / 46:00", t.text.toString())
    }

    @Test fun ilhaDoPlayerNaoRedesenhaComAMesmaFila() {
        val ilha = PlayerIsland(tela, lerFontes = false)
        val fila = listOf(BarraIlha.Evento(BarraIlha.Tipo.JOGO, "Jogo · Brasil x Argentina 21:00"))
        ilha.fila(fila)
        desenhar(ilha.view)
        assertFalse(suja(ilha.view))
        ilha.fila(fila.toList())   // a releitura de cada minuto: a mesma fila numa lista nova
        val evento = (0 until ilha.view.childCount).map { ilha.view.getChildAt(it) }.filterIsInstance<TextView>().last()
        assertFalse("a mesma fila não suja a ilha", suja(ilha.view) || suja(evento))
        ilha.fila(listOf(BarraIlha.Evento(BarraIlha.Tipo.JOGO, "Jogo · Brasil x Argentina 22:00")))
        assertTrue("fila nova redesenha", suja(evento))
    }

    /** Os relógios que rodam com a tela parada passam pela troca só-se-mudou (sem isso a regra volta sem ninguém ver). */
    @Test fun relogiosDosPlayersUsamATroca() {
        val podcast = CodeSource.file("PodcastPlayerActivity.kt").readText()
        for (v in listOf("passou", "falta", "termina", "rotulo")) assertTrue("podcast: $v", "$v.setTextIfChanged(" in podcast)
        val vod = CodeSource.file("VodPlayback.kt").readText()
        assertTrue("filme: tempo", "tempo.setTextIfChanged(" in vod)
        assertTrue("filme: selo de pausa", "estadoBarra.setTextIfChanged(" in vod)
    }
}
