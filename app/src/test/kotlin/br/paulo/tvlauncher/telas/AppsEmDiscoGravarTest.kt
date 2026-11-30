package br.paulo.tvlauncher.telas

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import br.paulo.tvlauncher.home.AppsEmDisco
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Gravação da lista de apps em disco quando algo falha (revisão de 30/11/2026 sobre o #740): PNG que não gravou não
 * vira arquivo de verdade, e uma queda no meio não deixa índice de um estilo em cima de PNGs de outro.
 * Falha simulada com uma PASTA no lugar do .tmp do PNG (o FileOutputStream não abre, como num disco que recusa).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34])
class AppsEmDiscoGravarTest {
    private val app = RuntimeEnvironment.getApplication()
    private val dir get() = File(app.cacheDir, "home-apps")

    private fun icone(cor: Int) = BitmapDrawable(app.resources, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(cor) })
    private fun reg(p: String) = AppsEmDisco.Registro(p, p, "k-$p", -1, false, 0L)
    private fun itens(cor: Int) = listOf("a.um", "b.dois").map { Triple(reg(it), icone(cor), null as Bitmap?) }
    private fun estiloNoDisco() = AppsEmDisco.ler(app)?.first

    @Test fun gravaEDepoisLe() {
        assertTrue(AppsEmDisco.gravar(app, "BANNER", itens(0xFF336699.toInt())))
        assertEquals("BANNER", estiloNoDisco())
        assertEquals(2, AppsEmDisco.ler(app)!!.second.size)
    }

    @Test fun pngQueNaoGravaNaoTrocaNadaEDevolveFalse() {
        assertTrue(AppsEmDisco.gravar(app, "BANNER", itens(0xFF336699.toInt())))
        File(dir, AppsEmDisco.arquivo("a.um", false) + ".tmp").mkdirs()   // o 1º PNG novo não consegue ser gravado
        assertFalse(AppsEmDisco.gravar(app, "REDONDO", itens(0xFF993366.toInt())))
        // Nada foi trocado: o índice velho continua valendo com os PNGs velhos dele.
        assertEquals("BANNER", estiloNoDisco())
    }

    @Test fun quedaNoMeioNaoDeixaIndiceDeOutroEstilo() {
        assertTrue(AppsEmDisco.gravar(app, "BANNER", itens(0xFF336699.toInt())))
        File(dir, AppsEmDisco.arquivo("b.dois", false) + ".tmp").mkdirs()  // o 1º PNG troca, o 2º falha
        assertFalse(AppsEmDisco.gravar(app, "REDONDO", itens(0xFF993366.toInt())))
        assertNull("índice BANNER em cima de PNG REDONDO", estiloNoDisco())
        // Na próxima vez, sem o defeito, grava tudo e volta a ler.
        File(dir, AppsEmDisco.arquivo("b.dois", false) + ".tmp").deleteRecursively()
        assertTrue(AppsEmDisco.gravar(app, "REDONDO", itens(0xFF993366.toInt())))
        assertNotNull(AppsEmDisco.ler(app))
        assertEquals("REDONDO", estiloNoDisco())
    }
}
