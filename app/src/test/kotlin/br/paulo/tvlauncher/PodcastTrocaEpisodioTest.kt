package br.paulo.tvlauncher

import android.content.Intent
import android.view.KeyEvent
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import br.paulo.tvlauncher.listen.PodcastFeed
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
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
 * Fluxo real do ⏩ ao trocar de episódio (#2151): a tela já mostra o episódio B, mas o serviço ainda tem o A carregado
 * (o pedido de B ainda não chegou ao serviço). Apertar ⏩ nesse intervalo mexia no A, que o dono nem vê.
 * Aqui: serviço de verdade (Robolectric), tela de verdade, tecla de verdade pelo dispatchKeyEvent. Só o ExoPlayer é
 * trocado por um falso que guarda a posição (o de verdade precisa de áudio e de rede; o endereço do episódio de teste
 * nem passa no bloqueio de rede da casa).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class PodcastTrocaEpisodioTest {

    /** ExoPlayer falso: guarda só a posição; o resto responde o valor neutro do tipo. */
    private class Posicao { @Volatile var ms = 0L }

    private fun playerFalso(pos: Posicao): ExoPlayer = Proxy.newProxyInstance(
        ExoPlayer::class.java.classLoader, arrayOf(ExoPlayer::class.java)
    ) { _, m, args ->
        when (m.name) {
            "getCurrentPosition" -> pos.ms
            "getDuration" -> C.TIME_UNSET
            "seekTo" -> { pos.ms = args.last() as Long; null }
            else -> when (m.returnType) {
                java.lang.Boolean.TYPE -> false
                java.lang.Integer.TYPE -> 0
                java.lang.Long.TYPE -> 0L
                java.lang.Float.TYPE -> 1f
                else -> null
            }
        }
    } as ExoPlayer

    private fun episodio(guid: String, titulo: String) = OuvirServico.EpisodioTocando(
        "https://exemplo.invalid/feed.xml", "Café com Ciência", "",
        PodcastFeed.Episodio(guid, titulo, "", 1_763_000_000_000L, 46 * 60, "https://exemplo.invalid/$guid.mp3",
            "audio/mpeg", 0, "", false, 0, 0, emptyList(), ""))

    private fun campo(alvo: Any, nome: String, valor: Any?) {
        alvo.javaClass.getDeclaredField(nome).apply { isAccessible = true }.set(alvo, valor)
    }

    private fun avancar(a: PodcastPlayerActivity) {
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        a.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD))
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
    }

    @Test fun avancarNaTelaDoEpisodioNovoNaoMexeNoVelho() {
        val a = episodio("ep-a", "Os vulcões do Pacífico")
        val b = episodio("ep-b", "A física do café")
        val servico = Robolectric.buildService(OuvirServico::class.java).create().get()
        val pos = Posicao().apply { ms = 60_000L }
        campo(servico, "player", playerFalso(pos))
        campo(servico, "episodio", a)

        val tela = Robolectric.buildActivity(
            PodcastPlayerActivity::class.java,
            Intent(RuntimeEnvironment.getApplication(), PodcastPlayerActivity::class.java).putExtra("ep", a.paraJson())
        ).setup().get()
        ShadowLooper.idleMainLooper(2, TimeUnit.SECONDS)

        // Contraste: tela e serviço no mesmo episódio, o ⏩ anda.
        avancar(tela)
        assertEquals("⏩ no episódio que toca anda", 60_000L + OuvirServico.AVANCAR_MS, pos.ms)

        // A tela passa para o B (o pedido ainda não chegou ao serviço, que segue no A): o ⏩ não mexe no A.
        val antes = pos.ms
        tela.intent = Intent(tela, PodcastPlayerActivity::class.java).putExtra("ep", b.paraJson())
        val onNew = PodcastPlayerActivity::class.java.getDeclaredMethod("onNewIntent", Intent::class.java).apply { isAccessible = true }
        onNew.invoke(tela, tela.intent)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        avancar(tela)
        assertEquals("⏩ com a tela no episódio novo não mexe no velho", antes, pos.ms)

        // Quando o serviço chega no B (aqui: o campo troca), o ⏩ volta a andar.
        campo(servico, "episodio", b)
        avancar(tela)
        assertEquals("⏩ de novo anda quando o serviço já está no episódio da tela", antes + OuvirServico.AVANCAR_MS, pos.ms)
        tela.finish()
    }
}
