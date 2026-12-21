package br.paulo.tvlauncher.observer

import org.junit.Assert.assertEquals
import org.junit.Test

class ColdOpenDeferTest {
    @Test fun partesDoArquivo() {
        assertEquals(setOf("adiar", "gpu"), ColdOpenDefer.partes(" adiar, gpu ,"))
        assertEquals(emptySet<String>(), ColdOpenDefer.partes(""))
        assertEquals(setOf("gpu"), ColdOpenDefer.partes("gpu\n"))
    }
}
