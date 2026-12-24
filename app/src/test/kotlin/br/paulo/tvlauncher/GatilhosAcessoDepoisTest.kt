package br.paulo.tvlauncher

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.Looper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.time.Duration

/**
 * O acesso às notificações dado DEPOIS de o serviço de teclas ligar tem de valer sem reiniciar o processo (24/12/2026):
 * antes [Gatilhos.iniciar] tentava ouvir as sessões de mídia uma vez só, e os gatilhos de mídia e o "Continuar" dos
 * outros apps ficavam mudos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [GatilhosAcessoDepoisTest.SessoesComAcesso::class])
@ConscryptMode(ConscryptMode.Mode.OFF)
class GatilhosAcessoDepoisTest {
    /** Como o MediaSessionManager de verdade: sem o acesso, SecurityException; tirar o acesso descarta os ouvintes. */
    @Implements(MediaSessionManager::class)
    class SessoesComAcesso {
        /** O de verdade pede o MediaServiceManager, que o Robolectric não cria: sem isto o getSystemService quebrava. */
        @Implementation protected fun __constructor__(c: Context) {}
        @Implementation fun addOnActiveSessionsChangedListener(l: MediaSessionManager.OnActiveSessionsChangedListener, c: ComponentName?, h: Handler?) {
            if (!acesso) throw SecurityException("Missing permission to control media.")
            if (l !in doApp) { doApp += l; doSistema += l }
        }
        @Implementation fun removeOnActiveSessionsChangedListener(l: MediaSessionManager.OnActiveSessionsChangedListener) { doApp -= l; doSistema -= l }
        @Implementation fun getActiveSessions(c: ComponentName?): List<MediaController> {
            if (!acesso) throw SecurityException("Missing permission to control media.")
            return emptyList()
        }
    }

    companion object {
        var acesso = false
        val doApp = ArrayList<MediaSessionManager.OnActiveSessionsChangedListener>()      // o que o processo acha que registrou
        val doSistema = ArrayList<MediaSessionManager.OnActiveSessionsChangedListener>()  // quem o Android avisa mesmo
    }

    private val ctx: Context = RuntimeEnvironment.getApplication()
    private fun iniciado(v: Boolean) = Gatilhos::class.java.getDeclaredField("iniciado").apply { isAccessible = true }.setBoolean(Gatilhos, v)

    @Before fun zera() { acesso = false; doApp.clear(); doSistema.clear(); iniciado(false) }
    @After fun solta() = iniciado(false)

    private fun ouvinteLiga(o: OuvinteNotificacoes) {
        o.onListenerConnected()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(9))   // espera o 1º quadro da HOME, com teto de 8 s
    }

    @Test fun acessoDadoDepoisLigaAsSessoes() {
        Gatilhos.iniciar(ctx)
        assertEquals("sem acesso ninguém ouve", 0, doSistema.size)
        acesso = true
        val o = Robolectric.setupService(OuvinteNotificacoes::class.java)
        ouvinteLiga(o)
        assertEquals("acesso dado: as sessões passam a ser ouvidas", 1, doSistema.size)
        ouvinteLiga(o)
        assertEquals("religar não duplica", 1, doSistema.size)
    }

    @Test fun acessoTiradoEDevolvidoVoltaAOuvir() {
        acesso = true
        Gatilhos.iniciar(ctx)
        assertEquals(1, doSistema.size)
        acesso = false; doSistema.clear()      // o Android descarta quem perdeu o acesso
        acesso = true
        ouvinteLiga(Robolectric.setupService(OuvinteNotificacoes::class.java))
        assertEquals(1, doSistema.size)
    }
}
