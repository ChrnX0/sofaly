package br.paulo.tvlauncher

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fotos do descanso indo do interno para o pen drive (ExternalStore.mover): nada some, nada duplica. */
class ExternalStoreMoveTest {
    private fun pasta() = Files.createTempDirectory("pen").toFile()

    @Test fun moveTudoEApagaDoInterno() {
        val de = pasta(); val para = pasta()
        File(de, "praia.jpg").writeBytes(ByteArray(3000) { it.toByte() })
        File(de, "gato.png").writeText("x")
        ExternalStore.mover(de, para)
        assertEquals(setOf("praia.jpg", "gato.png"), para.list()!!.toSet())
        assertEquals(3000L, File(para, "praia.jpg").length())
        assertTrue(File(para, "praia.jpg").readBytes().contentEquals(ByteArray(3000) { it.toByte() }))
        assertEquals(0, de.list()!!.size)
    }

    @Test fun temporarioFicaEMovendoVelhoSome() {
        val de = pasta(); val para = pasta()
        File(de, ".envio123.tmp").writeText("meio envio")
        File(para, ".movendo-velha.jpg").writeText("caiu no meio")
        ExternalStore.mover(de, para)
        assertTrue(File(de, ".envio123.tmp").exists())          // envio em curso não é mexido
        assertFalse(File(para, ".movendo-velha.jpg").exists())   // sobra de cópia interrompida
        assertFalse(File(para, ".envio123.tmp").exists())
    }

    @Test fun mesmoNomeMesmoTamanhoApagaDoInternoOutroTamanhoGuardaAsDuas() {
        val de = pasta(); val para = pasta()
        File(de, "igual.jpg").writeText("abc"); File(para, "igual.jpg").writeText("abc")
        File(de, "outra.jpg").writeText("interno"); File(para, "outra.jpg").writeText("pen")
        ExternalStore.mover(de, para)
        assertFalse(File(de, "igual.jpg").exists())
        assertEquals("interno", File(de, "outra.jpg").readText())   // nunca sobrescreve nem apaga foto diferente
        assertEquals("pen", File(para, "outra.jpg").readText())
    }

    @Test fun juntasSemPenEhUmaPasta() {
        val i = pasta(); val p = pasta()
        assertEquals(listOf(i), ExternalStore.juntas(i, i))
        assertEquals(listOf(p, i), ExternalStore.juntas(p, i))
    }
}
