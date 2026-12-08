package br.paulo.tvlauncher.telas

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.view.View
import androidx.test.platform.app.InstrumentationRegistry
import br.paulo.tvlauncher.AppContext
import br.paulo.tvlauncher.MainActivity
import br.paulo.tvlauncher.alarm.TocandoAgora
import br.paulo.tvlauncher.home.SplashOverlay
import br.paulo.tvlauncher.listen.TocandoAgoraTv
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.settings.Extras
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * "Tocando agora (lê o que está tocando na TV)", sem TV (checklist 249; 04/12/2026). Uma música de outro app (aqui,
 * uma sessão de mídia "Spotify" de mentira, pelo mesmo MediaSessionManager que a TV usa) e a HOME de verdade:
 * - chave desligada (fábrica): a pílula não aparece, mesmo com música tocando;
 * - ligada: a pílula aparece com o título e o artista (sem artista, o nome do app), e o leitor de tela diz "Tocando agora: …";
 * - pausada há mais de 10 min: some; pausada há pouco: fica, e o leitor diz que está pausada;
 * - o resumo em texto (painel e adb) diz "▶ título — artista (app)".
 * Não verificado: o acesso do ouvinte de notificações ligado pelo shell numa TV e a música de um app de verdade.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class TocandoAgoraFluxoTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val spotify = "com.spotify.tv.android"
    private lateinit var sessao: MediaSession

    @Before fun preparar() {
        ChaveiroDeTeste.instalar(); AppContext.app = app
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        SplashOverlay.setEnabled(app, false)
        System.setProperty("https.proxyHost", "127.0.0.1"); System.setProperty("https.proxyPort", "9")
        // O app que toca, com nome: a pílula mostra o nome do app.
        shadowOf(app.packageManager).installPackage(android.content.pm.PackageInfo().apply {
            packageName = spotify
            applicationInfo = android.content.pm.ApplicationInfo().apply { packageName = spotify; nonLocalizedLabel = "Spotify" }
        })
        sessao = MediaSession(app, "teste")
    }

    @After fun limpar() {
        Extras.prefs(app).edit().clear().commit()
        sessao.release()
    }

    /** Uma sessão de mídia do "Spotify" no MediaSessionManager, no estado [estado], atualizado há [haMs]. */
    private fun tocar(estado: Int, haMs: Long = 0L, artista: String? = "Toquinho") {
        // O relógio desde o boot do Robolectric começa perto de zero: anda o bastante para "pausou há haMs" caber nele.
        ShadowSystemClock.advanceBy(Duration.ofMillis(haMs + 1000))
        val c = MediaController(app, sessao.sessionToken)
        shadowOf(c).setPackageName(spotify)
        shadowOf(c).setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Aquarela")
            .apply { if (artista != null) putString(MediaMetadata.METADATA_KEY_ARTIST, artista) }.build())
        shadowOf(c).setPlaybackState(PlaybackState.Builder()
            .setState(estado, 30_000L, 1f, SystemClock.elapsedRealtime() - haMs).build())
        shadowOf(app.getSystemService(MediaSessionManager::class.java)).addController(c)
    }

    private fun ligarChave() = Extras.prefs(app).edit().putBoolean(Extras.Chave.TOCANDO_AGORA.name, true).commit()

    private fun home(): MainActivity {
        val a = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        repeat(15) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        a.ui.post(a.tarefasPilulas.tocando)
        repeat(15) { Thread.sleep(100); ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS) }
        return a
    }

    @Test fun chaveDesligadaNaoMostra() {
        assertFalse("desligado de fábrica", Extras.ligado(app, Extras.Chave.TOCANDO_AGORA))
        tocar(PlaybackState.STATE_PLAYING)
        assertNull(TocandoAgoraTv.paraHome(app))
        val a = home()
        assertTrue(a.tocando.pronta)
        assertEquals(View.GONE, a.tocando.capsula.visibility)
        assertEquals(app.getString(R.string.ta_desligado, app.getString(R.string.extras_tocando), app.getString(R.string.extras_titulo)),
            TocandoAgoraTv.texto(app))
        a.finish()
    }

    @Test fun ligadaMostraOQueTocaNaHome() {
        ligarChave()
        tocar(PlaybackState.STATE_PLAYING)
        val a = home()
        assertEquals("pílula na HOME", View.VISIBLE, a.tocando.capsula.visibility)
        assertEquals("Aquarela", a.tocando.titulo.text.toString())
        assertEquals("o artista ao lado", "Toquinho", a.tocando.sub.text.toString())
        assertEquals(spotify, a.tocando.pacote)
        assertEquals(app.getString(R.string.l75_pilula, "Aquarela", "Toquinho"), a.tocando.pilula.contentDescription)
        assertEquals("▶ Aquarela — Toquinho (Spotify)", TocandoAgoraTv.texto(app))
        a.finish()
    }

    @Test fun semArtistaMostraONomeDoApp() {
        ligarChave()
        tocar(PlaybackState.STATE_PLAYING, artista = null)
        val a = home()
        assertEquals(View.VISIBLE, a.tocando.capsula.visibility)
        assertEquals("Spotify", a.tocando.sub.text.toString())
        a.finish()
    }

    @Test fun pausadaHaPoucoFicaPausadaHaMuitoSome() {
        ligarChave()
        tocar(PlaybackState.STATE_PAUSED, haMs = 60_000L)
        val a = home()
        assertEquals("pausada há 1 min: fica", View.VISIBLE, a.tocando.capsula.visibility)
        assertEquals(app.getString(R.string.l75_pilula_paused, "Aquarela", a.tocando.sub.text.toString()), a.tocando.pilula.contentDescription)
        a.finish()

        shadowOf(app.getSystemService(MediaSessionManager::class.java)).clearControllers()
        tocar(PlaybackState.STATE_PAUSED, haMs = TocandoAgora.PAUSADA_MAX_MS + 60_000L)
        assertNull("pausada há mais de 10 min: some", TocandoAgoraTv.paraHome(app))
        val b = home()
        assertEquals(View.GONE, b.tocando.capsula.visibility)
        b.finish()
    }
}
