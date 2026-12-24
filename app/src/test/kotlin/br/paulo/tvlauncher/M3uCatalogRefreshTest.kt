package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.player.FonteTv
import br.paulo.tvlauncher.player.M3u
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.PlayerDados
import br.paulo.tvlauncher.player.catalogoVelho
import br.paulo.tvlauncher.player.filmes
import br.paulo.tvlauncher.player.filmesParaTela
import br.paulo.tvlauncher.telas.ChaveiroDeTeste
import br.paulo.tvlauncher.telas.RedeDeTeste
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * Filmes de lista M3U (24/12/2026): a tela abria pelo cache e só conferia a validade das contas Xtream. Quem usa uma lista
 * M3U só para Filmes e Séries via para sempre o catálogo da primeira vez.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class M3uCatalogRefreshTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()
    private fun lista(vararg filmes: String) = "#EXTM3U\n" + filmes.mapIndexed { i, n ->
        "#EXTINF:-1 group-title=\"Filmes\",$n\nhttp://lista.invalid/movie/u/p/${100 + i}.mkv\n" }.joinToString("")

    private var instalouChaveiro = false

    @Before fun antes() {
        // O chaveiro de mentira é global na JVM: quem o instalou o tira no fim (UnreadableStoreTest depende de NÃO haver).
        instalouChaveiro = java.security.Security.getProvider("AndroidKeyStore") == null
        ChaveiroDeTeste.instalar()
    }
    @After fun depois() {
        RedeDeTeste.desligar()
        if (instalouChaveiro) java.security.Security.removeProvider("AndroidKeyStore")
    }

    private fun guardarLista(): java.io.File {
        val f = PlayerArmazem.adicionar(ctx, "Lista", FonteTv.TIPO_M3U, "http://lista.invalid/lista.m3u").getOrThrow()
        return PlayerArmazem.arquivoCanais(ctx, f).apply { writeText(PlayerDados.canaisParaJson(M3u.ler(lista("Raízes (2016)")), f)) }
    }

    @Test fun listaVencidaAtualizaAoAbrirFilmes() {
        val cache = guardarLista()
        assertFalse("lista de agora vale", PlayerCarga.catalogoVelho(ctx, series = false))
        cache.setLastModified(System.currentTimeMillis() - 13 * 3_600_000L)
        RedeDeTeste.ligar { u -> if (u.endsWith("/lista.m3u")) lista("Raízes (2016)", "O Último Voo (2019)") else null }
        val atualizou = CountDownLatch(1)
        assertEquals("abre na hora com a guardada", 1, PlayerCarga.filmesParaTela(ctx) { atualizou.countDown() }.size)
        assertTrue("a lista vencida é baixada em segundo plano", atualizou.await(10, TimeUnit.SECONDS))
        assertEquals("a próxima abertura traz o filme novo", 2, PlayerCarga.filmes(ctx, soCache = true).size)
    }
}
