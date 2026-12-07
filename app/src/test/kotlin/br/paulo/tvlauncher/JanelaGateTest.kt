package br.paulo.tvlauncher

import android.app.Activity
import android.app.Dialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/**
 * Janela que abre depois de a tela fechar (caça de corridas, 04/12/2026): o trabalho em fundo termina, o
 * `runOnUiThread` chama `show()` e a Activity já foi destruída. No Android isso lança BadTokenException e derruba o
 * launcher. Toda janela passa pela [JanelaTv], que não abre se a dona já fechou.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class JanelaGateTest {
    @Test fun janelaDeTelaFechadaNaoAbre() {
        val c = Robolectric.buildActivity(Activity::class.java).setup()
        val a = c.get()
        val viva = JanelaTv(a); viva.show()
        assertTrue("com a tela viva, abre", viva.isShowing)
        viva.dismiss()
        c.pause().stop().destroy()
        val cru = Dialog(a); cru.show()
        assertTrue("controle: o Dialog cru abre por cima de uma tela destruída (na TV: BadTokenException)", cru.isShowing)
        cru.dismiss()
        val j = JanelaTv(a); j.show()
        assertFalse("a JanelaTv não abre sobre tela destruída", j.isShowing)
        val caixa = CaixaTv(a).setTitle("x").setPositiveButton("ok", null).show()
        assertFalse("a CaixaTv também não", caixa.isShowing)
    }

    @Test fun telaFechandoTambemNaoAbre() {
        val c = Robolectric.buildActivity(Activity::class.java).setup()
        c.get().finish()
        val j = JanelaTv(c.get()); j.show()
        assertFalse(j.isShowing)
    }

    @Test fun ninguemCriaDialogCru() {
        val cru = Regex("""(?<![A-Za-z.])(android\.app\.)?Dialog\(""")
        val achados = CodeSource.all().filter { it.name != "JanelaTv.kt" }.flatMap { f ->
            f.readLines().withIndex().filter { (_, l) -> !l.trimStart().startsWith("//") && !l.trimStart().startsWith("*") && cru.containsMatchIn(l) }
                .map { (i, _) -> "${f.name}:${i + 1}" }
        }.toList()
        assertEquals("Dialog cru: use JanelaTv (não abre sobre tela fechada)", emptyList<String>(), achados)
    }
}
