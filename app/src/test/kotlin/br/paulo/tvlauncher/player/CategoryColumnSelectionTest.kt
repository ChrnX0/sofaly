package br.paulo.tvlauncher.player

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ListView
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.Duration

/**
 * Uma linha "selecionada" só, na lista que tem o foco (Sala, 03/12/2026: o dump de acessibilidade da tela de canais trazia
 * "Esportes" e "Dc Comics 24 Horas" selecionadas juntas). Sem toque cada ListView guarda a sua posição selecionada, e o
 * Android marca essa linha no nó mesmo com o foco em outra lista (AbsListView.onInitializeAccessibilityNodeInfoForItem).
 * Aqui o nó de cada linha é montado como o delegate da ListView monta (ListItemAccessibilityDelegate), com o foco andando
 * pelas listas da coluna e pela lista de canais.
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class CategoryColumnSelectionTest {

    @Test fun soUmaLinhaSelecionadaENaListaComFoco() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        val a = Robolectric.buildActivity(Activity::class.java).setup().get()
        val canais = listOf(
            Canal("sp1", "SporTV", 39, "Esportes", url = "http://x/1"),
            Canal("sp2", "ESPN", 40, "Esportes", url = "http://x/2"),
            Canal("dc1", "Batman 24h", 101, "Dc Comics 24 Horas", url = "http://x/3"),
            Canal("dc2", "Superman 24h", 102, "Dc Comics 24 Horas", url = "http://x/4"),
            Canal("ab1", "Globo SP", 2, "Abertos", url = "http://x/5"),
            Canal("ab2", "Band SP", 5, "Abertos", url = "http://x/6"),
        )
        val tela = PlayerListaTela(a, { _, _ -> }, {}, {}, {}, {}, { _, _ -> })
        a.setContentView(tela.raiz)
        tela.abrir(canais, Guia(emptyList()), emptySet(), emptyList(), "g:Abertos", canais[4])
        assentar(a)

        val listas = listViews(tela.raiz)
        // Ações, fixas (Esportes), categorias A-Z e os canais.
        assertEquals(4, listas.size)
        val (acoes, fixas, rola) = listas
        val canaisLista = listas[3]
        assertTrue("o foco abre nos canais", canaisLista.hasFocus())
        conferir("abertura", listas, canaisLista)

        // Como na Sala: o foco passa por Esportes (fixas)...
        fixas.requestFocus(); fixas.setSelection(0); assentar(a)
        conferir("foco em Esportes", listas, fixas)
        assertTrue(selecionadas(listas).single().second.startsWith("Esportes"))

        // ... e o ▼ leva para as categorias até "Dc Comics 24 Horas" (pular() + mais um ▼).
        rola.requestFocus(); rola.setSelection(0); assentar(a)
        rola.setSelection(1); assentar(a)
        conferir("foco nas categorias", listas, rola)
        assertTrue(selecionadas(listas).single().second.startsWith("Dc Comics 24 Horas"))

        // Uma ação do bloco fixo.
        acoes.requestFocus(); acoes.setSelection(1); assentar(a)
        conferir("foco nas ações", listas, acoes)

        // De volta aos canais: a coluna para de dizer que tem linha selecionada.
        canaisLista.requestFocus(); assentar(a)
        conferir("de volta aos canais", listas, canaisLista)
    }

    /** No máximo uma linha selecionada em todas as listas, e ela é da lista com foco. */
    private fun conferir(passo: String, listas: List<ListView>, comFoco: ListView) {
        assertTrue("$passo: a lista certa tem o foco", comFoco.hasFocus())
        val sel = selecionadas(listas)
        assertTrue("$passo: mais de uma linha selecionada: $sel", sel.size <= 1)
        sel.forEach { (l, nome) -> assertTrue("$passo: '$nome' selecionada numa lista sem foco", l === comFoco) }
        listas.filter { it !== comFoco }.forEach { l ->
            assertFalse(l.hasFocus())
            // Sem seleção, também sem a ação "limpar seleção" (o nó não pode oferecer o que diz não ter).
            (0 until l.childCount).forEach { k ->
                assertFalse("$passo: ação de limpar seleção numa lista sem foco", no(l, k).actionList
                    .contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLEAR_SELECTION))
            }
        }
    }

    /** (lista, texto da linha) de cada linha à vista cujo nó diz selected=true. */
    private fun selecionadas(listas: List<ListView>): List<Pair<ListView, String>> = listas.flatMap { l ->
        (0 until l.childCount).mapNotNull { k ->
            val v = l.getChildAt(k)
            if (no(l, k).isSelected) l to (v.contentDescription?.toString() ?: textos(v)) else null
        }
    }

    /** O nó da linha [k] à vista, montado como o ListItemAccessibilityDelegate da ListView monta. */
    private fun no(l: ListView, k: Int): AccessibilityNodeInfo {
        val v = l.getChildAt(k)
        val info = AccessibilityNodeInfo.obtain()
        v.onInitializeAccessibilityNodeInfo(info)
        l.onInitializeAccessibilityNodeInfoForItem(v, l.firstVisiblePosition + k, info)
        return info
    }

    private fun textos(v: View): String = when (v) {
        is android.widget.TextView -> v.text.toString()
        is ViewGroup -> (0 until v.childCount).joinToString(" ") { textos(v.getChildAt(it)) }.trim()
        else -> ""
    }

    private fun listViews(v: View): List<ListView> = when (v) {
        is ListView -> if (v.isShown && v.count > 0) listOf(v) else emptyList()
        is ViewGroup -> (0 until v.childCount).flatMap { listViews(v.getChildAt(it)) }
        else -> emptyList()
    }

    private fun assentar(a: Activity) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        val raiz = a.window.decorView
        raiz.measure(View.MeasureSpec.makeMeasureSpec(raiz.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(raiz.height, View.MeasureSpec.EXACTLY))
        raiz.layout(0, 0, raiz.width, raiz.height)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }
}
