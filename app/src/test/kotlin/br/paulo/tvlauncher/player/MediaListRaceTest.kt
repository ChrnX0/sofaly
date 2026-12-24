package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.listen.TranscricaoNuvem
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** O que a tela da TV e o painel mudam ao mesmo tempo (ler, mudar e gravar): nenhuma troca apaga a outra. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class MediaListRaceTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    /** Roda [f] com 0 até [n] - 1, uma thread para cada, todas largando juntas. */
    private fun juntas(n: Int, f: (Int) -> Unit) {
        val largada = CountDownLatch(1)
        (0 until n).map { i -> thread { largada.await(); f(i) } }.also { largada.countDown() }.forEach { it.join() }
    }

    @Test fun minutosDeTranscricaoSomamTodos() {
        val gastar = TranscricaoNuvem::class.java.getDeclaredMethod("gastar", Context::class.java, Float::class.javaPrimitiveType).apply { isAccessible = true }
        val antes = TranscricaoNuvem.restanteHoje(ctx)
        juntas(8) { repeat(50) { gastar.invoke(TranscricaoNuvem, ctx, 0.125f) } }   // 0,125 soma sem arredondar
        assertEquals(antes - 50f, TranscricaoNuvem.restanteHoje(ctx), 0f)
    }

    @Test fun repositoriosSomadosJuntosFicam() {
        val n = LojaCurada.MAX_REPOS
        repeat(20) { rodada ->
            ctx.getSharedPreferences("loja_curada", 0).edit().clear().commit()
            juntas(n) { LojaCurada.definirRepo(ctx, "dono/app$it", remover = false) }
            assertEquals("rodada $rodada", (0 until n).map { "dono/app$it" }.toSet(), LojaCurada.repos(ctx).toSet())
            juntas(n) { LojaCurada.definirRepo(ctx, "dono/app$it", remover = true) }
            assertEquals("rodada $rodada", emptyList<String>(), LojaCurada.repos(ctx))
        }
    }

    @Test fun addonsTiradosJuntosSaem() {
        val manifesto = (AddonsProtocolo.lerManifesto("""{"id":"a.b","version":"1.0.0","name":"A","types":["movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"x","name":"X"}]}""") as AddonsProtocolo.Leitura.Ok).m
        val todos = (0 until AddonsProtocolo.MAX_ADDONS).map { AddonsProtocolo.Instalado("https://a$it.example", manifesto.copy(id = "a.b$it")) }
        repeat(20) { rodada ->
            ctx.getSharedPreferences(AddonsTv.PREFS, 0).edit().putString("lista", AddonsProtocolo.paraJson(todos)).commit()
            assertEquals(todos.size, AddonsTv.instalados(ctx).size)
            juntas(todos.size) { AddonsTv.remover(ctx, todos[it].base) }
            assertEquals("rodada $rodada", emptyList<String>(), AddonsTv.instalados(ctx).map { it.base })
        }
    }

    @Test fun addonsInstaladosJuntosFicam() {
        val manifesto = (AddonsProtocolo.lerManifesto("""{"id":"a.b","version":"1.0.0","name":"A","types":["movie"],"resources":["catalog"],
            "catalogs":[{"type":"movie","id":"x","name":"X"}]}""") as AddonsProtocolo.Leitura.Ok).m
        val n = AddonsProtocolo.MAX_ADDONS
        juntas(n) { AddonsTv.guardar(ctx, AddonsProtocolo.Instalado("https://a$it.example", manifesto.copy(id = "a.b$it"))) }
        assertEquals(n, AddonsTv.instalados(ctx).size)
        assertEquals("a lista tem limite", false, AddonsTv.guardar(ctx, AddonsProtocolo.Instalado("https://mais.example", manifesto.copy(id = "a.mais"))))
    }

    @Test fun opcoesLigadasJuntasFicam() {
        val s = ServicosFilmes.Servico.TRAKT
        val liga = listOf<(SincronizarFilmes.Opcoes) -> SincronizarFilmes.Opcoes>(
            { it.copy(interesses = true) }, { it.copy(assistidos = true) }, { it.copy(continuar = true) }, { it.copy(contar = true) })
        repeat(20) { rodada ->
            assertEquals(true, ServicosSync.mudarOpcoes(ctx, s) { SincronizarFilmes.Opcoes() })
            juntas(liga.size) { ServicosSync.mudarOpcoes(ctx, s, liga[it]) }
            assertEquals("rodada $rodada", SincronizarFilmes.Opcoes(true, true, true, true), ServicosSync.opcoes(ctx, s))
        }
    }
}
