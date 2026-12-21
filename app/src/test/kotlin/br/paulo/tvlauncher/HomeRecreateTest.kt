package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** recriar() e assinaturaDoLayout() da HOME moram em HomeRecreate (refatoração G, 08/12/2026); o estado fica na MainActivity. */
class HomeRecreateTest {
    private val home get() = CodeSource.file("MainActivity.kt").readText()
    private val refaz get() = CodeSource.file("HomeRecreate.kt").readText()

    @Test fun aMainActivityNaoDeclaraAsFuncoes() {
        assertFalse(Regex("""fun recriar\(""").containsMatchIn(home))
        assertFalse(Regex("""fun assinaturaDoLayout\(""").containsMatchIn(home))
        assertTrue(refaz.contains("internal fun MainActivity.recriar(motivo: String)"))
        assertTrue(refaz.contains("internal fun MainActivity.assinaturaDoLayout()"))
    }

    /** As travas do #619 e do #712 continuam na mesma ordem: pedido repetido, HOME parada ou apagada, recreate num post. */
    @Test fun asTravasSeguemEmOrdem() {
        val corpo = refaz.substringAfter("fun MainActivity.recriar(")
        var desde = 0
        for (x in listOf("if (recriando || isFinishing || isDestroyed) return", "SafeRecreate.homeAgora(parada, acesa)",
                "recriarPendente = motivo", "recriando = true", "ScreenTrail.marcar(\"recriar_\$motivo\"",
                "ui.post { if (!isFinishing && !isDestroyed) recreateOnce() }")) {
            val i = corpo.indexOf(x, desde)
            assertTrue("fora de ordem ou sumiu: $x", i >= 0)
            desde = i
        }
        // O estado continua na MainActivity (outros arquivos da HOME o leem e escrevem).
        for (c in listOf("internal var recriando = false", "internal var recriarPendente: String? = null", "internal var parada = false"))
            assertTrue(c, home.contains(c))
    }
}
