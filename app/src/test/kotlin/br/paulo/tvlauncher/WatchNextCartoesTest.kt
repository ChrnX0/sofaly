package br.paulo.tvlauncher

import android.database.MatrixCursor
import android.media.tv.TvContract.WatchNextPrograms as W
import br.paulo.tvlauncher.home.CruzOnda3
import br.paulo.tvlauncher.home.WatchNextTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/**
 * Lacuna 3 da comparação com concorrentes (AT4K 1.4, LTvLauncher): cartões de "continuar" dos outros apps pelo Watch Next.
 * Aqui só com linhas FALSAS (a conferência numa TV com Watch Next preenchido fica para a sessão guiada).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class WatchNextCartoesTest {
    private val colunas = arrayOf(W.COLUMN_PACKAGE_NAME, W.COLUMN_TITLE, W.COLUMN_WATCH_NEXT_TYPE,
        W.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, W.COLUMN_DURATION_MILLIS, W.COLUMN_POSTER_ART_URI)

    private fun cursor(vararg l: Array<Any?>) = MatrixCursor(colunas).also { m -> l.forEach { m.addRow(it) } }

    @Test fun leLinhasDoCursor() {
        val l = WatchNextTv.deCursor(cursor(arrayOf("com.a", "Serie 1", 0, 600_000L, 2_400_000L, "http://x/p.jpg")))
        assertEquals(1, l.size)
        assertEquals("com.a", l[0].pacote); assertEquals("Serie 1", l[0].titulo)
        assertEquals(600_000L, l[0].posicaoMs); assertEquals("http://x/p.jpg", l[0].imagem)
    }

    @Test fun soContinuarSemOsNossosSemRepetirELimitaPorApp() {
        val linhas = ArrayList<Array<Any?>>()
        linhas += arrayOf("tv.sofaly.launcher", "Nosso", 0, 1L, 10L, null)        // o nosso pacote: fora
        linhas += arrayOf("com.a", "Proximo ep", 1, 0L, 100L, null)               // tipo NEXT: fora
        linhas += arrayOf("com.a", "  Filme X ", 0, 50L, 100L, null)
        linhas += arrayOf("com.b", "filme x", 0, 10L, 100L, null)                 // mesmo título, outro app: fica
        linhas += arrayOf("com.a", "filme x", 0, 50L, 100L, null)                 // repetido no mesmo app: fora
        linhas += arrayOf("com.a", "Sem duracao", 0, 5L, 0L, null)
        for (i in 1..6) linhas += arrayOf("com.a", "Extra $i", 0, 1L, 2L, null)
        val c = WatchNextTv.cartoesContinuar(WatchNextTv.deCursor(cursor(*linhas.toTypedArray()), 50), "tv.sofaly.launcher")
        assertEquals(4, c.count { it.programa.pacote == "com.a" })
        assertTrue(c.none { it.programa.pacote == "tv.sofaly.launcher" })
        assertEquals(50, c.first { it.programa.pacote == "com.a" }.progresso)
        assertEquals(-1, c.first { it.programa.titulo == "Sem duracao" }.progresso)
        assertEquals(1, c.count { it.programa.pacote == "com.b" })
    }

    @Test fun tabelaVaziaNaoGeraCartao() {
        assertTrue(WatchNextTv.cartoesContinuar(WatchNextTv.deCursor(cursor()), "tv.sofaly.launcher").isEmpty())
    }

    @Test fun totalNuncaPassaDoMaximo() {
        val todos = (1..30).map { WatchNextTv.Programa("com.p$it", "T$it", 0, 1, 2, null) }
        assertEquals(12, WatchNextTv.cartoesContinuar(todos, "x").size)
    }

    /** A HOME liga a lógica à cruz de Assistir: chave própria (desligada de fábrica), fora do modo infantil, e o OK abre o app do programa. */
    @Test fun aHomeLigaOCartaoAChaveDoParaVer() {
        val covers = CodeSource.file("HomeContinueLoad.kt").readText()
        val refresh = CodeSource.file("HomeCrossWorlds.kt").readText()   // os mundos saíram da atualizarCruz (14/12/2026)
        val bloco = covers.substringAfter("capasDaHome.outros = ").substringBefore("}.getOrNull() else null")
        assertTrue(bloco.contains("!continuarCruz.infantil"))
        assertTrue(bloco.contains("CruzOnda3.CHAVE_OUTROS"))
        assertTrue(bloco.contains("cartoesContinuar("))
        val item = refresh.substringAfter("capasDaHome.outros?.").substringBefore("val pendrives")
        assertTrue(item.contains("CruzOnda3.CHAVE_OUTROS"))
        assertTrue(item.contains("abrir(o.cartao.programa.pacote)"))
        assertTrue(item.contains("assistir +="))
        assertEquals(0, CruzOnda3.padrao(CruzOnda3.CHAVE_OUTROS))   // 22/11: "Continuar" fica DESLIGADO de fábrica
        assertTrue(CruzOnda3.padrao(CruzOnda3.CHAVE_PARAVER) != 0)
    }
}
