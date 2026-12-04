package br.paulo.tvlauncher.telas

import android.content.Intent
import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.ConfigLauncherActivity
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.input.EfeitosSom
import br.paulo.tvlauncher.resources.R
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowAudioEffect
import org.robolectric.shadows.ShadowLooper
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Configurações › TV e filmes › Volume parecido entre canais e Voz mais clara, sem TV (checklist 544 e 545; 04/12/2026):
 * - aparelho sem o efeito DynamicsProcessing: as duas linhas nem aparecem (as de legenda ficam);
 * - com o efeito: as duas aparecem desligadas; OK liga e desliga cada uma, e o leitor diz o estado;
 * - o player (EfeitosSom.aplicar, chamado por PlayerActivity/VodActivity com estas chaves) prende um DynamicsProcessing
 *   ligado na sessão de áudio dele com qualquer das duas ligada, e nenhum com as duas desligadas.
 * O efeito é o do Robolectric (ShadowDynamicsProcessing); se o som muda de verdade só se ouve na TV.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class SomAcessivelFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
    }

    @After fun limpar() { ShadowAudioEffect.reset() }

    private fun comEfeitoNoAparelho() = ShadowAudioEffect.addEffect(AudioEffect.Descriptor(
        AudioEffect.EFFECT_TYPE_DYNAMICS_PROCESSING.toString(), UUID.randomUUID().toString(), "Insert", "Dynamics Processing", "AOSP"))

    private fun textos(v: View): List<String> = when (v) {
        is TextView -> listOf(v.text.toString())
        is ViewGroup -> (0 until v.childCount).flatMap { textos(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun linha(v: View, titulo: String): View? {
        if (v.javaClass.simpleName == "LinhaCfg" && textos(v).firstOrNull() == titulo) return v
        return (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { linha(g.getChildAt(it), titulo) } }
    }

    private fun abrir(): ConfigLauncherActivity {
        val c = Robolectric.buildActivity(ConfigLauncherActivity::class.java,
            Intent(app, ConfigLauncherActivity::class.java).putExtra(ConfigLauncherActivity.EXTRA_ABA, 1)).setup().get()
        ShadowLooper.idleMainLooper(1500, TimeUnit.MILLISECONDS)
        return c
    }

    /** O efeito que o player prendeu agora (campo privado de EfeitosSom) e a sessão de áudio dele. */
    private fun efeito(p: EfeitosSom): DynamicsProcessing? =
        EfeitosSom::class.java.getDeclaredField("efeito").apply { isAccessible = true }.get(p) as DynamicsProcessing?
    private fun sessao(p: EfeitosSom): Int = EfeitosSom::class.java.getDeclaredField("sessao").apply { isAccessible = true }.getInt(p)

    private fun estado(titulo: String, ligado: Boolean) =
        "$titulo: ${app.getString(if (ligado) R.string.cl_ligado else R.string.cl_desligado)}"

    @Test fun semOEfeitoNoAparelhoAsDuasNemAparecem() {
        assertFalse(EfeitosSom.disponivel())
        val c = abrir()
        val raiz = c.window.decorView
        assertTrue("as de legenda ficam", linha(raiz, app.getString(R.string.acess_legenda_fundo)) != null)
        assertNull(linha(raiz, app.getString(R.string.acess_volume)))
        assertNull(linha(raiz, app.getString(R.string.acess_voz)))
        c.finish()
    }

    @Test fun cadaChaveLigaEDesligaEOPlayerUsaOEfeito() {
        comEfeitoNoAparelho()
        assertTrue(EfeitosSom.disponivel())
        val c = abrir()
        val volume = app.getString(R.string.acess_volume)
        val voz = app.getString(R.string.acess_voz)
        val lVolume = linha(c.window.decorView, volume)!!
        val lVoz = linha(c.window.decorView, voz)!!
        assertEquals("vem desligada", estado(volume, false), lVolume.contentDescription)
        assertEquals("vem desligada", estado(voz, false), lVoz.contentDescription)

        // Sem chave, o player não prende efeito nenhum (o som passa como veio).
        val player = EfeitosSom()
        player.aplicar(7, EfeitosSom.volumeIgual(app), EfeitosSom.vozClara(app))
        assertNull(efeito(player))

        lVolume.performClick()
        assertEquals(estado(volume, true), lVolume.contentDescription)
        assertTrue(EfeitosSom.volumeIgual(app)); assertFalse(EfeitosSom.vozClara(app))
        player.aplicar(7, EfeitosSom.volumeIgual(app), EfeitosSom.vozClara(app))
        var dp = efeito(player)
        assertTrue("é o DynamicsProcessing ligado", dp is DynamicsProcessing && dp.enabled)
        assertEquals("na sessão do player", 7, sessao(player))

        lVoz.performClick()
        assertEquals(estado(voz, true), lVoz.contentDescription)
        lVolume.performClick()
        assertEquals(estado(volume, false), lVolume.contentDescription)
        assertFalse(EfeitosSom.volumeIgual(app)); assertTrue(EfeitosSom.vozClara(app))
        player.aplicar(9, EfeitosSom.volumeIgual(app), EfeitosSom.vozClara(app))
        dp = efeito(player)
        assertTrue("só a voz clara também prende o efeito", dp is DynamicsProcessing && dp.enabled)
        assertEquals(9, sessao(player))

        lVoz.performClick()
        assertFalse(EfeitosSom.vozClara(app))
        player.aplicar(9, EfeitosSom.volumeIgual(app), EfeitosSom.vozClara(app))
        assertNull("as duas desligadas: o efeito sai", efeito(player))
        c.finish()

        // A escolha fica: reabrir as Configurações mostra o que estava.
        EfeitosSom.definir(app, br.paulo.tvlauncher.player.PlayerAcessivel.VOZ_CLARA, true)
        val c2 = abrir()
        assertEquals(estado(voz, true), linha(c2.window.decorView, voz)!!.contentDescription)
        c2.finish()
    }
}
