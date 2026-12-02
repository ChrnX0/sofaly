package br.paulo.tvlauncher.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** A memória única de imagens (ImageCache): teto em bytes, LRU e a volta pela referência fraca. */
class ImageMemoryTest {
    /** Um "bitmap" de mentira: o tamanho é o que se diz e pode ser "reciclado". */
    private class Img(val size: Long) { var recycled = false }

    private fun memoria(max: Long) = ImageMemory<Img>(max, sizeOf = { it.size }, usable = { !it.recycled })

    @Test fun guardaAteOTetoEDescartaAMaisAntiga() {
        val m = memoria(100)
        val a = Img(40); val b = Img(40); val c = Img(40)
        m.put("a", a); m.put("b", b)
        assertEquals(80, m.bytes())
        m.get("a")              // "a" foi usada: a mais antiga passa a ser "b"
        m.put("c", c)
        assertEquals(listOf(a, c), m.values())
        assertEquals(80, m.bytes())
    }

    @Test fun trocarAMesmaChaveNaoSomaDuasVezes() {
        val m = memoria(100)
        m.put("a", Img(30)); m.put("a", Img(50))
        assertEquals(50, m.bytes()); assertEquals(1, m.count())
    }

    @Test fun maiorQueOTetoNaoFicaMasNaoDerrubaAsOutrasSemPrecisar() {
        val m = memoria(100)
        val a = Img(10)
        m.put("a", a)
        m.put("grande", Img(500))
        assertEquals(0, m.bytes())   // a grande entrou e empurrou tudo para fora, como o LruCache do Android
        assertEquals(0, m.count())
        assertSame(a, m.get("a"))    // mas "a" ainda vive (referência fraca): volta sem decodificar de novo
        assertEquals(10, m.bytes())
    }

    @Test fun clearEsqueceOTetoMasOQueAindaVivePodeVoltar() {
        val m = memoria(100)
        val a = Img(10)
        m.put("a", a)
        m.clear()
        assertEquals(0, m.bytes()); assertEquals(0, m.count())
        assertSame(a, m.get("a"))
    }

    @Test fun recicladaNaoVolta() {
        val m = memoria(100)
        val a = Img(10)
        m.put("a", a)
        a.recycled = true
        assertNull(m.get("a"))
        assertEquals(0, m.bytes())   // a conta usa o tamanho anotado na entrada, não o de agora
        m.clear()
        assertNull(m.get("a"))       // nem pela referência fraca
    }

    @Test fun oTamanhoAnotadoNaEntradaValeNaSaida() {
        val m = ImageMemory<Img>(100, sizeOf = { if (it.recycled) 0 else it.size }, usable = { true })
        val a = Img(60)
        m.put("a", a)
        a.recycled = true            // um bitmap reciclado mede 0; a conta não pode cair para -60 na saída
        m.put("b", Img(60))
        assertEquals(60, m.bytes())
    }
}
