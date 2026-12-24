package br.paulo.tvlauncher

import android.net.Uri
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.FormatoAoVivo
import br.paulo.tvlauncher.player.LiveRecusa
import java.util.TimeZone
import java.util.concurrent.TimeUnit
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper

/**
 * TV de volta no provedor que só atende HLS (rodada final, 24/12/2026): o ao vivo trocava o .ts pelo .m3u8, mas o
 * programa que já passou era pedido sempre em .ts, recusado quatro vezes, e acabava em "sem sinal". A PlayerActivity
 * inteira, com o erro que o Media3 entrega.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class ArchiveFormatTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val canal = Canal(id = "c1", numero = 1, nome = "Canal 1", grupo = "", url = "http://127.0.0.1:9/live/ana/x/1.ts")
    private val programa = TvDeVolta.Programa(1_762_862_400_000L, 1_762_866_000_000L, "Filme", "", true)
    private var tela: ActivityController<PlayerActivity>? = null

    @Before fun app() { AppContext.app = ctx }
    @After fun limpa() { runCatching { tela?.pause()?.stop()?.destroy() } }

    private fun f(nome: String) = PlayerActivity::class.java.getDeclaredField(nome).apply { isAccessible = true }
    private fun tocarPassado(a: PlayerActivity, p: TvDeVolta.Programa = programa) = Class.forName("br.paulo.tvlauncher.player.PlayerOptionsKt")
        .declaredMethods.first { it.name == "tocarArquivo" }.apply { isAccessible = true }.invoke(null, a, p, 0L)
    private fun abrir(): PlayerActivity {
        val a = Robolectric.buildActivity(PlayerActivity::class.java).also { tela = it }.setup().get()
        f("atual").set(a, canal); f("arquivoFuso").set(a, TimeZone.getTimeZone("UTC"))
        return a
    }
    private fun endereco(a: PlayerActivity) = (f("player").get(a) as ExoPlayer).currentMediaItem!!.localConfiguration!!.uri.toString()
    private fun recusar(a: PlayerActivity, codigo: Int) {
        val e = HttpDataSource.InvalidResponseCodeException(codigo, null, null, emptyMap(), DataSpec(Uri.parse(endereco(a))), ByteArray(0))
        (f("ouvinte").get(a) as Player.Listener).onPlayerError(PlaybackException("recusado", e, PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS))
    }

    @Test fun recusadoEmTsPedeOMesmoProgramaEmHls_umaVezNaHora() {
        val a = abrir()
        tocarPassado(a)
        assertEquals("http://127.0.0.1:9/timeshift/ana/x/60/2025-11-11:12-00/1.ts", endereco(a))
        recusar(a, 403)
        assertEquals("http://127.0.0.1:9/timeshift/ana/x/60/2025-11-11:12-00/1.m3u8", endereco(a))
        assertEquals("segue no programa, não no ao vivo", programa, f("arquivo").get(a))
        recusar(a, 403)
        assertTrue("o segundo não insiste na hora", endereco(a).endsWith(".m3u8"))
        ShadowLooper.idleMainLooper(2_100, TimeUnit.MILLISECONDS)
        assertTrue("a nova tentativa volta ao .ts", endereco(a).endsWith(".ts"))
    }

    @Test fun servidorJaAnotadoComecaEmHls() {
        FormatoAoVivo.lembrarHls(ctx, canal.url)
        val a = abrir()
        tocarPassado(a)
        assertTrue(endereco(a).endsWith("/1.m3u8"))
        recusar(a, 405)   // no passado este servidor só tem .ts: volta para ele
        assertTrue(endereco(a).endsWith("/1.ts"))
    }

    @Test fun aoVivoTambemTrocaNo405() {
        val a = abrir()
        PlayerActivity::class.java.declaredMethods.first { it.name.startsWith("tocar") && it.parameterTypes.size == 2 && it.parameterTypes[0] == Canal::class.java }
            .apply { isAccessible = true }.invoke(a, canal, canal.url)
        assertTrue(endereco(a).endsWith("/live/ana/x/1.ts"))
        recusar(a, 405)
        assertTrue(endereco(a).endsWith("/live/ana/x/1.m3u8"))
        assertTrue(FormatoAoVivo.deveUsarHls(ctx, canal.url))
        assertFalse("405 não é bloqueio da conta", LiveRecusa.recusa(405))
    }
}
