package br.paulo.tvlauncher.telas

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.VodActivity
import br.paulo.tvlauncher.input.EfeitosSom
import br.paulo.tvlauncher.player.PlayerAcessivel
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/**
 * "Legenda com fundo preto" e "Legenda amarela" (checklist 542/543, 04/12/2026), sem TV: a regra das cores já tem
 * teste puro (PlayerAcessivelTest); aqui a chave das Configurações chega à legenda de verdade da VodActivity ao abrir
 * um vídeo. Também a posição em cima (elevação 6.5), que usa o mesmo caminho.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class VodLegendaAcessivelTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @After fun limpa() { app.getSharedPreferences(PlayerAcessivel.PREFS, 0).edit().clear().commit() }

    /** Abre um vídeo da rede (sem tocar de verdade) e devolve a TextView da legenda depois de pintada. */
    private fun legenda(): TextView {
        AppContext.app = app
        System.setProperty("http.proxyHost", "127.0.0.1"); System.setProperty("http.proxyPort", "9")
        val i = Intent(app, VodActivity::class.java).putExtra("url", "http://192.0.2.20:8096/videos/ferias.mkv").putExtra("titulo", "Férias")
        val a = Robolectric.buildActivity(VodActivity::class.java, i).setup().get()
        repeat(15) { Thread.sleep(100); ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS) }
        val f = VodActivity::class.java.getDeclaredField("legenda").apply { isAccessible = true }
        return (f.get(a) as TextView).also { a.finish() }
    }

    private fun fundo(t: TextView) = (t.background as GradientDrawable).color!!.defaultColor

    @Test fun padraoBrancaComFundoLeveESombra() {
        val t = legenda()
        assertEquals(PlayerAcessivel.BRANCO, t.currentTextColor)
        assertEquals(PlayerAcessivel.FUNDO_LEVE, fundo(t))
        assertEquals(true, t.shadowRadius > 0f)
        assertEquals(Gravity.BOTTOM, (t.layoutParams as FrameLayout.LayoutParams).gravity and Gravity.VERTICAL_GRAVITY_MASK)
    }

    @Test fun fundoPretoSemSombra() {
        EfeitosSom.definir(app, PlayerAcessivel.LEGENDA_FUNDO, true)
        val t = legenda()
        assertEquals(PlayerAcessivel.BRANCO, t.currentTextColor)
        assertEquals(PlayerAcessivel.FUNDO_PRETO, fundo(t))
        assertEquals(0f, t.shadowRadius, 0f)
    }

    @Test fun amarelaEFundoPreto() {
        EfeitosSom.definir(app, PlayerAcessivel.LEGENDA_FUNDO, true)
        EfeitosSom.definir(app, PlayerAcessivel.LEGENDA_AMARELA, true)
        val t = legenda()
        assertEquals(PlayerAcessivel.AMARELO, t.currentTextColor)
        assertEquals(PlayerAcessivel.FUNDO_PRETO, fundo(t))
    }

    @Test fun legendaEmCima() {
        EfeitosSom.definir(app, PlayerAcessivel.LEGENDA_ALTO, true)
        assertEquals(Gravity.TOP, (legenda().layoutParams as FrameLayout.LayoutParams).gravity and Gravity.VERTICAL_GRAVITY_MASK)
    }
}
