package br.paulo.tvlauncher.telas

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.listen.CapaOuvir
import br.paulo.tvlauncher.listen.CruzOuvir
import br.paulo.tvlauncher.listen.IconeOuvir
import br.paulo.tvlauncher.settings.FocusStyle
import br.paulo.tvlauncher.settings.SystemLook
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * "Foco em vidro e só o ícone em foco anima", sem TV (checklist 30; 04/12/2026), nas telas de verdade:
 * - foco em vidro fosco (#785): no tema de fábrica (Vidro colorido) e no Vidro, a linha das Configurações em foco ganha o
 *   vidro claro (branco a 16%) com fio creme de 2 dp, não a placa branca cheia; nos Azulejos o foco continua o anel;
 * - só o ícone em foco anima (#742): na cruz de Rádio/Podcasts/Jogos (CruzOuvir), com vários itens de ícone animado, só o
 *   ícone do item escolhido faz o gesto; os ícones das prateleiras vizinhas ficam parados; ao andar com ▼ o gesto passa
 *   para o novo; sem o foco na cruz, nenhum anima; e entre um gesto e outro o ícone descansa 30 s (nenhum quadro pedido).
 * O desenho em si (o quanto o vidro "parece" fosco) só se vê em captura na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class FocoVidroEIconeTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val temaAntes = SystemLook.atual

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    @After fun limpar() { SystemLook.gravar(app, temaAntes); SystemLook.atual = temaAntes; FocusStyle.ler(app) }

    // ------------------------------------------------------------------------------------------ foco em vidro fosco

    private fun linhas(v: View): List<View> = when {
        v.javaClass.simpleName == "LinhaCfg" -> listOf(v)
        v is ViewGroup -> (0 until v.childCount).flatMap { linhas(v.getChildAt(it)) }
        else -> emptyList()
    }

    /** O fundo da primeira linha focável da aba Tela inicial, com o foco nela. */
    private fun fundoEmFoco(): GradientDrawable {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 0)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        val l = linhas(c.window.decorView).first { it.isFocusable && it.isShown }
        assertTrue("a linha pega o foco", l.requestFocus())
        ShadowLooper.idleMainLooper(500, TimeUnit.MILLISECONDS)
        assertTrue(l.isFocused)
        val f = l.background
        c.finish()
        assertTrue("o foco é uma caixa desenhada: ${f?.javaClass?.simpleName}", f is GradientDrawable)
        return f as GradientDrawable
    }

    private fun usarTema(t: SystemLook) {
        SystemLook.gravar(app, t); SystemLook.atual = t
        FocusStyle.voltarAoTema(app)
    }

    @Test fun nosTemasDeVidroOFocoEVidroFosco() {
        assertEquals("o de fábrica é o Vidro colorido", SystemLook.GLASS_COLOR, SystemLook.ler(app))
        for (t in listOf(SystemLook.GLASS_COLOR, SystemLook.GLASS)) {
            usarTema(t)
            assertEquals("$t: foco do tema", FocusStyle.VEIL, FocusStyle.lerNoFoco(app))
            val f = fundoEmFoco()
            assertEquals("$t: vidro claro (branco a 16%), não a placa branca", Estilo.VEU_TINTA, f.color!!.defaultColor)
            val s = shadowOf(f)
            assertEquals("$t: fio creme", Estilo.VEU_BORDA, s.strokeColor)
            assertEquals("$t: fio de 2 dp", (Estilo.VEU_BORDA_DP * app.resources.displayMetrics.density).toInt(), s.strokeWidth)
            assertTrue("$t: translúcido", android.graphics.Color.alpha(f.color!!.defaultColor) < 0x80)
        }
    }

    @Test fun nosAzulejosOFocoContinuaOAnel() {
        usarTema(SystemLook.TILES)
        assertEquals(FocusStyle.RING, FocusStyle.lerNoFoco(app))
        val f = fundoEmFoco()
        assertEquals(Estilo.FOCO_CARTAO, f.color!!.defaultColor)
        assertEquals(Estilo.TEXTO, shadowOf(f).strokeColor)
    }

    // ------------------------------------------------------------------------------------ só o ícone em foco anima

    private fun vivo(i: IconeOuvir): Boolean = IconeOuvir::class.java.getDeclaredField("vivo").apply { isAccessible = true }.getBoolean(i)

    /** Todos os ícones da cruz: os das prateleiras (ImageView) e os dos itens (dentro da capa). */
    private fun icones(v: View): List<IconeOuvir> = when (v) {
        is CapaOuvir -> listOfNotNull(v.icone as? IconeOuvir)
        is ImageView -> listOfNotNull(v.drawable as? IconeOuvir)
        is ViewGroup -> (0 until v.childCount).flatMap { icones(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun tecla(cruz: CruzOuvir, k: Int) {
        cruz.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k)); cruz.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    }

    @Test fun soOIconeDoItemEmFocoAnima() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val raiz = FrameLayout(a)
        a.setContentView(raiz)
        val cruz = CruzOuvir(a, Typeface.DEFAULT, Typeface.DEFAULT_BOLD)
        val outro = View(a).apply { isFocusable = true }
        raiz.addView(cruz, FrameLayout.LayoutParams(-1, -1)); raiz.addView(outro, FrameLayout.LayoutParams(10, 10))
        // Todos com ícone que tem gesto (COM_GESTO): se os vizinhos animassem, apareceria aqui.
        fun item(id: String, t: IconeOuvir.Tipo) = CruzOuvir.Item(id, id, "", t)
        cruz.definir(listOf(
            CruzOuvir.Prateleira("a", "A", IconeOuvir.Tipo.FAVORITAS, listOf(
                item("a1", IconeOuvir.Tipo.PERTO), item("a2", IconeOuvir.Tipo.BUSCAR), item("a3", IconeOuvir.Tipo.GENEROS))),
            CruzOuvir.Prateleira("b", "B", IconeOuvir.Tipo.RECENTES, listOf(item("b1", IconeOuvir.Tipo.PAIS), item("b2", IconeOuvir.Tipo.NOVOS))),
            CruzOuvir.Prateleira("c", "C", IconeOuvir.Tipo.GENEROS, listOf(item("c1", IconeOuvir.Tipo.REDE))),
        ), "a" to null)
        assertTrue(cruz.requestFocus())
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)

        fun animando() = icones(cruz).filter { vivo(it) }
        assertEquals("a1", cruz.itemAtual()?.id)
        assertEquals("só um ícone anima", 1, animando().size)
        assertEquals("é o do item em foco", IconeOuvir.Tipo.PERTO, animando().single().tipo)

        tecla(cruz, KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("a2", cruz.itemAtual()?.id)
        assertEquals("o gesto passa para o novo", listOf(IconeOuvir.Tipo.BUSCAR), animando().map { it.tipo })

        tecla(cruz, KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals("b1", cruz.itemAtual()?.id)
        assertEquals("na outra prateleira, também só o escolhido", listOf(IconeOuvir.Tipo.PAIS), animando().map { it.tipo })

        // Foco fora da cruz: nenhum ícone anima.
        assertTrue(outro.requestFocus())
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)
        assertFalse(cruz.hasFocus())
        assertEquals("sem foco, ninguém anima", emptyList<IconeOuvir.Tipo>(), animando().map { it.tipo })
        a.finish()
    }

    @Test fun entreUmGestoEOutroDescansa30s() {
        val d = IconeOuvir.DURACAO_MS
        val descanso = IconeOuvir.DESCANSO_MS
        assertEquals(30_000L, descanso)
        // Durante o gesto, um quadro a cada ~33 ms; logo depois dele, nada até o fim dos 30 s.
        assertTrue(IconeCruz.proximoEm(d / 2, d, descanso) < 100)
        assertEquals(-1f, IconeCruz.faseEm(d + 10, d, descanso))
        assertEquals("o próximo quadro só depois do descanso", descanso - 10, IconeCruz.proximoEm(d + 10, d, descanso))
        assertTrue("e volta a mexer", IconeCruz.faseEm(d + descanso + 10, d, descanso) >= 0f)
    }
}
