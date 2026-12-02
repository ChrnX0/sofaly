package br.paulo.tvlauncher.image

import java.lang.ref.WeakReference
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * O livro das imagens sem bitmap de verdade (refatoração G, etapa 5, 02/12/2026): a limpeza da lista e o registro dos
 * caches de fora (MainActivity.capas...) são lógica pura; aqui os "bitmaps" e as "telas" são objetos quaisquer.
 */
class ImageLedgerTest {
    private class Tela(val n: Int)

    private val nomes = listOf("t.a", "t.b", "t.c", "t.d", "t.falha")

    @After fun nadaSobra() {
        // O livro é global: cada teste tira o que registrou (ou o dono morre e sai sozinho).
        val sobras = ImageLedger.cacheSizes().map { it.first }.filter { it in nomes }
        assertTrue("sobrou $sobras", sobras.isEmpty())
    }

    // ---------------------------------------------------------------- prune

    @Test fun pruneTiraMortosERepetidosEGuardaAPrimeiraAnotacao() {
        val a = Any(); val b = Any()
        val lista = mutableListOf("x" to a, "morto" to null, "y" to b, "z" to a, "w" to b)
        ImageLedger.prune(lista) { it.second }
        assertEquals(listOf("x", "y"), lista.map { it.first })
    }

    @Test fun pruneComparaPorIdentidadeNaoPorIgualdade() {
        // Dois bitmaps iguais em conteúdo são duas memórias: só o MESMO objeto é repetição.
        val lista = mutableListOf("a" to "igual".toCharArray().concatToString(), "b" to "igual".toCharArray().concatToString())
        ImageLedger.prune(lista) { it.second }
        assertEquals(2, lista.size)
    }

    // ---------------------------------------------------------------- caches de fora

    @Test fun cacheRegistradoApareceComAMedida() {
        val tela = Tela(3)
        ImageLedger.registerCache("t.a", tela) { t -> ImageLedger.CacheSize(t.n, t.n * 1000L) }
        assertEquals(ImageLedger.CacheSize(3, 3000L), ImageLedger.cacheSizes().toMap()["t.a"])
        ImageLedger.unregisterCache("t.a", tela)
        assertNull(ImageLedger.cacheSizes().toMap()["t.a"])
    }

    @Test fun mesmoNomeTrocaPelaTelaNovaEATelaVelhaNaoApagaANova() {
        val velha = Tela(1); val nova = Tela(2)
        ImageLedger.registerCache("t.b", velha) { t -> ImageLedger.CacheSize(t.n, 0) }
        ImageLedger.registerCache("t.b", nova) { t -> ImageLedger.CacheSize(t.n, 0) }
        ImageLedger.unregisterCache("t.b", velha)   // onDestroy da velha depois do onCreate da nova
        assertEquals(2, ImageLedger.cacheSizes().toMap()["t.b"]?.count)
        ImageLedger.unregisterCache("t.b", nova)
    }

    @Test fun medidaQueFalhaFicaDeForaSemDerrubarARegua() {
        val tela = Tela(1)
        ImageLedger.registerCache("t.falha", tela) { _ -> error("mapa mudou no meio") }
        ImageLedger.registerCache("t.c", tela) { t -> ImageLedger.CacheSize(t.n, 1) }
        val m = ImageLedger.cacheSizes().toMap()
        assertNull(m["t.falha"])
        assertEquals(1, m["t.c"]?.count)
        ImageLedger.unregisterCache("t.falha", tela); ImageLedger.unregisterCache("t.c", tela)
    }

    @Test fun registrarNaoPrendeATela() {
        val ref = registrarTelaSemGuardar()
        // GC não tem hora marcada: insiste até 5 s, alocando lixo entre as voltas para empurrar a coleta.
        var lixo: Any? = null
        repeat(250) { if (ref.get() != null) { lixo = ByteArray(1 shl 20); System.gc(); Thread.sleep(20) } }
        lixo.hashCode()
        assertNull("o livro segurou a Activity (vazamento)", ref.get())
        assertNull(ImageLedger.cacheSizes().toMap()["t.d"])   // dono morto: sai da lista
    }

    private fun registrarTelaSemGuardar(): WeakReference<Tela> {
        val tela = Tela(7)
        ImageLedger.registerCache("t.d", tela) { t -> ImageLedger.CacheSize(t.n, 0) }
        assertTrue(ImageLedger.cacheSizes().toMap().containsKey("t.d"))
        return WeakReference(tela)
    }
}
