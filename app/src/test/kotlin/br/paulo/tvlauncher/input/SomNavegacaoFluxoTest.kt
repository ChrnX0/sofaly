package br.paulo.tvlauncher.input

import android.media.AudioManager
import android.view.KeyEvent
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.home.SonsCruz
import br.paulo.tvlauncher.settings.Extras
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAudioManager

/**
 * "Clique ao navegar nas outras telas" (checklist 251/528, 04/12/2026), sem TV: a tecla que o serviço de acessibilidade
 * repassa ao [SomNavegacaoTv] vira um efeito de som do Android só com a chave ligada, uma tela NOSSA na frente e a
 * cruz (que tem os sons dela) fora da frente. O Robolectric não guarda `playSoundEffect`, então uma sombra anota cada um.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [SomNavegacaoFluxoTest.SombraDoSom::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SomNavegacaoFluxoTest {
    /** Anota os efeitos pedidos (tipo, volume). */
    @Implements(AudioManager::class)
    class SombraDoSom : ShadowAudioManager() {
        @Implementation
        protected fun playSoundEffect(efeito: Int, volume: Float) { tocados += efeito to volume }
        companion object { val tocados = mutableListOf<Pair<Int, Float>>() }
    }

    private val app get() = RuntimeEnvironment.getApplication()
    private val tocados get() = SombraDoSom.tocados

    @Before fun prepara() {
        AppContext.app = app
        SombraDoSom.tocados.clear()
        SomNavegacaoTv.pacoteNaFrente = app.packageName   // o serviço anota assim a cada janela que abre
        SonsCruz.naFrente = false
    }

    @After fun limpa() {
        SomNavegacaoTv.pacoteNaFrente = null
        SonsCruz.naFrente = false
        Extras.prefs(app).edit().clear().commit()
    }

    private fun ligar() = Extras.prefs(app).edit().putBoolean(Extras.Chave.SOM_NAVEGACAO.name, true).commit()
    private fun apertar(tecla: Int, acao: Int = KeyEvent.ACTION_DOWN) = SomNavegacaoTv.tecla(app, KeyEvent(acao, tecla))

    @Test fun desligadoDeFabricaNaoToca() {
        assertEquals(false, Extras.ligado(app, Extras.Chave.SOM_NAVEGACAO))
        apertar(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(emptyList<Pair<Int, Float>>(), tocados)
    }

    @Test fun ligadoCadaSetaEOkTemOSeuSomBaixo() {
        ligar()
        apertar(KeyEvent.KEYCODE_DPAD_UP); apertar(KeyEvent.KEYCODE_DPAD_DOWN)
        apertar(KeyEvent.KEYCODE_DPAD_LEFT); apertar(KeyEvent.KEYCODE_DPAD_RIGHT)
        apertar(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(listOf(AudioManager.FX_FOCUS_NAVIGATION_UP, AudioManager.FX_FOCUS_NAVIGATION_DOWN,
            AudioManager.FX_FOCUS_NAVIGATION_LEFT, AudioManager.FX_FOCUS_NAVIGATION_RIGHT, AudioManager.FX_KEY_CLICK),
            tocados.map { it.first })
        assertEquals(true, tocados.all { it.second == 0.3f })
    }

    @Test fun soUmSomPorToqueEOutrasTeclasNaoTocam() {
        ligar()
        apertar(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.ACTION_UP)   // soltar a tecla não toca de novo
        apertar(KeyEvent.KEYCODE_VOLUME_UP)
        apertar(KeyEvent.KEYCODE_BACK)
        assertEquals(emptyList<Pair<Int, Float>>(), tocados)
    }

    @Test fun dentroDeOutroAppNaoToca() {
        ligar()
        SomNavegacaoTv.pacoteNaFrente = "com.google.android.youtube.tv"
        apertar(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(emptyList<Pair<Int, Float>>(), tocados)
    }

    @Test fun naCruzComOsSonsDelaNaoDobra() {
        ligar()
        SonsCruz.naFrente = true
        apertar(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals("os sons da cruz vêm ligados de fábrica e calam o clique", 0, tocados.size)
        SonsCruz.definir(app, false)
        apertar(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(listOf(AudioManager.FX_FOCUS_NAVIGATION_UP), tocados.map { it.first })
    }
}
