package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import br.paulo.tvlauncher.player.Guia
import br.paulo.tvlauncher.player.PlayerGradeView
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.ConscryptMode

/**
 * #1596: com o Guia aberto na TV ao vivo, a lista de canais continuava na árvore do leitor de tela atrás dele (e o
 * "faltam N min" que muda sozinho gerava aviso de mudança). Aqui: abrir() tira os irmãos do leitor, fechar() devolve o
 * valor que cada um tinha, e abrir duas vezes seguidas não perde o valor original.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
class GuiaEscondeListaDoLeitorTest {
    @Test fun guiaAbertoEscondeIrmaosEFecharDevolve() {
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val raiz = FrameLayout(a)
        val lista = View(a).apply { importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES }
        val outro = View(a)   // fica no padrão (AUTO)
        val grade = PlayerGradeView(a, {}, {})
        raiz.addView(lista); raiz.addView(outro); raiz.addView(grade)
        a.setContentView(raiz)

        grade.abrir(emptyList(), Guia(emptyList()), "Guia", null)
        grade.abrir(emptyList(), Guia(emptyList()), "Guia", null)   // reabrir sem fechar não pode guardar o valor já escondido
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, lista.importantForAccessibility)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, outro.importantForAccessibility)

        grade.fechar()
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, lista.importantForAccessibility)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, outro.importantForAccessibility)
    }
}
