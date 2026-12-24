package br.paulo.tvlauncher

import android.content.Context
import br.paulo.tvlauncher.family.PerfilDados
import br.paulo.tvlauncher.player.Episodio
import br.paulo.tvlauncher.player.FichaSerie
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.Posicao
import br.paulo.tvlauncher.player.ProgressoSerie
import br.paulo.tvlauncher.player.Serie
import br.paulo.tvlauncher.player.UltimoEpisodio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * "Continuar" e progresso das séries (rodada final, 24/12/2026): o progresso era um arquivo só para todos os perfis e
 * cada um apagava o do outro; e a tela de Séries gravava a cópia que tinha na memória, apagando o que a voz, o painel ou
 * a sincronia gravaram no meio.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class SeriesDataRaceTest {
    private val ctx get() = RuntimeEnvironment.getApplication()
    private val serie = Serie("1", "c1", "Série Um")
    private val eps = listOf(Episodio("11", 1, 1, "Um"), Episodio("12", 1, 2, "Dois"))
    private val ficha = FichaSerie(temporadas = mapOf(1 to eps))
    private fun ultimo(id: String) = UltimoEpisodio(id, 1, 1, "Ep $id", "mp4", 1_000)

    private fun perfil(chave: String) = File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).writeText(chave)
    @Before fun semPerfil() { limpar() }
    @After fun limpar() {
        File(ctx.filesDir, PerfilDados.ARQUIVO_ATIVO).delete()
        PlayerArmazem.pasta(ctx).listFiles()?.filter { it.name.startsWith("series_") }?.forEach { it.delete() }
    }

    @Test fun cadaPerfilTemOSeuProgresso() {
        val daAna = mapOf("c1:s1" to ProgressoSerie(3, 10, 0))
        perfil("ana"); PlayerArmazem.definirProgressoSeries(ctx, daAna)
        perfil("beto"); PlayerArmazem.definirProgressoSeries(ctx, mapOf("c1:s2" to ProgressoSerie(1, 8, 0)))
        perfil("ana"); assertEquals(daAna, PlayerArmazem.progressoSeries(ctx))
    }

    /** Depois da atualização: o arquivo de antes continua valendo, e gravar num perfil não o apaga. */
    @Test fun oProgressoDeAntesDaAtualizacaoContinua() {
        val antes = mapOf("c1:s1" to ProgressoSerie(3, 10, 0))
        PlayerArmazem.definirProgressoSeries(ctx, antes)
        perfil("ana")
        assertEquals(antes, PlayerArmazem.progressoSeries(ctx))
        PlayerArmazem.definirProgressoSeries(ctx, antes + ("c1:s2" to ProgressoSerie(1, 8, 0)))
        assertEquals(2, PlayerArmazem.progressoSeries(ctx).size)
        perfil(""); assertEquals(antes, PlayerArmazem.progressoSeries(ctx))
    }

    /** A tela com [ultimos] e [progresso] lidos antes; as funções da ficha são internas do :ui. */
    private fun tela(): SeriesActivity {
        val a = Robolectric.buildActivity(SeriesActivity::class.java).create().get()
        por(a, "ultimos", PlayerArmazem.ultimosEpisodios(ctx)); por(a, "progresso", PlayerArmazem.progressoSeries(ctx))
        return a
    }
    private fun por(a: SeriesActivity, campo: String, v: Any) =
        generateSequence<Class<*>>(SeriesActivity::class.java) { it.superclass }
            .firstNotNullOf { c -> c.declaredFields.firstOrNull { it.name == campo } }.apply { isAccessible = true }.set(a, v)
    private fun chamar(classe: String, nome: String, vararg args: Any?) = Class.forName("br.paulo.tvlauncher.player.$classe")
        .declaredMethods.first { it.name == nome && it.parameterTypes.size == args.size }.apply { isAccessible = true }.invoke(null, *args)

    private fun esperar(oque: String, pronto: () -> Boolean) {
        val ate = System.currentTimeMillis() + 10_000
        while (!pronto()) { assertTrue("não aconteceu: $oque", System.currentTimeMillis() < ate); Thread.sleep(20) }
    }

    @Test fun aFichaNaoApagaOProgressoQueOutroCaminhoGravou() {
        PlayerArmazem.definirUltimosEpisodios(ctx, mapOf("c1:s2" to ultimo("21")))
        val a = tela()
        // Com a tela aberta, o livro do histórico grava o progresso de outra série.
        PlayerArmazem.definirProgressoSeries(ctx, mapOf("c1:s2" to ProgressoSerie(4, 8, 0)))
        por(a, "posicoes", mapOf(eps[0].chave("c1") to Posicao(60_000, 60_000, 1)))
        chamar("SeriesDetailKt", "atualizarProgresso", a, serie, ficha)
        esperar("progresso da série aberta") { "c1:s1" in PlayerArmazem.progressoSeries(ctx) }
        assertEquals(setOf("c1:s1", "c1:s2"), PlayerArmazem.progressoSeries(ctx).keys)
    }

    /** A trava vale entre processos: enquanto outro processo a segura, a gravação espera (e depois soma ao que ele gravou). */
    @Test fun esperaOutroProcessoTerminarDeGravar() {
        val trava = File(PlayerArmazem.pasta(ctx), "dados.lock")
        val fonte = File(ctx.cacheDir, "Segura.java").apply {
            writeText("public class Segura { public static void main(String[] a) throws Exception { " +
                "try (var r = new java.io.RandomAccessFile(a[0], \"rw\"); var l = r.getChannel().lock()) { " +
                "System.out.println(\"PRESO\"); System.out.flush(); System.in.read(); } } }")
        }
        val jvm = File(System.getProperty("java.home"), "bin/java").path
        val outro = ProcessBuilder(jvm, fonte.path, trava.path).redirectErrorStream(true).start()
        try {
            val linhas = outro.inputStream.bufferedReader()
            assertTrue("o outro processo não segurou a trava", generateSequence { linhas.readLine() }.any { it == "PRESO" })
            val gravou = java.util.concurrent.CountDownLatch(1)
            Thread { PlayerArmazem.mudarUltimosEpisodios(ctx) { it + ("c1:s1" to ultimo("11")) }; gravou.countDown() }.start()
            assertTrue("gravou sem esperar", !gravou.await(500, java.util.concurrent.TimeUnit.MILLISECONDS))
            PlayerArmazem.definirUltimosEpisodios(ctx, mapOf("c1:s9" to ultimo("91")))   // o que o outro processo gravou
            outro.outputStream.close()
            assertTrue("não gravou depois da trava", gravou.await(10, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(setOf("c1:s1", "c1:s9"), PlayerArmazem.ultimosEpisodios(ctx).keys)
        } finally { outro.destroyForcibly() }
    }

    @Test fun tocarNaoTrazDeVoltaASerieTiradaPorVoz() {
        PlayerArmazem.definirUltimosEpisodios(ctx, mapOf("c1:s2" to ultimo("21")))
        val a = tela()
        PlayerArmazem.definirUltimosEpisodios(ctx, mapOf("c1:s3" to ultimo("31")))   // a voz tirou a s2 e abriu a s3
        chamar("SeriesPlaybackKt", "tocar", a, serie, eps[0], true)
        esperar("último episódio da série aberta") { "c1:s1" in PlayerArmazem.ultimosEpisodios(ctx) }
        assertEquals(setOf("c1:s1", "c1:s3"), PlayerArmazem.ultimosEpisodios(ctx).keys)
    }
}
