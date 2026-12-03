package br.paulo.tvlauncher

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.HomeCruz
import org.junit.After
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

/**
 * O nome do item em foco na árvore de acessibilidade (caça 02/12/2026, revisão da v483706: na barra única ele só mudava
 * 10 a 20 s depois do passo, às vezes só na virada do minuto).
 *
 * A HOME faz a parte dela (a cruz troca a descrição e manda TYPE_VIEW_FOCUSED a cada passo: [crossAnnouncesFocusOnEveryStep]).
 * O que ficava velho era o cache do NOSSO serviço: o Android não liga os eventos que o mantêm em dia para um serviço
 * que só pediu typeWindowStateChanged (ver [TvAccessibility.freshRoot]). Quem lê a tela sob pedido esquece o cache antes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class AccessibilityFreshTreeTest {
    /** Serviço de mentira: só grava a ordem das chamadas. */
    private class FakeService(private val root: AccessibilityNodeInfo?) : AccessibilityService() {
        val calls = ArrayList<String>()
        override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
        override fun onInterrupt() {}
        override fun clearCache(): Boolean { calls += "clearCache"; return true }
        override fun getRootInActiveWindow(): AccessibilityNodeInfo? { calls += "root"; return root }
    }

    /** Nó que conta quantas vezes foi relido no app. */
    private class CountingNode : AccessibilityNodeInfo() {
        var refreshes = 0
        override fun refresh(): Boolean { refreshes++; return true }
    }

    @After fun tearDown() { TvAccessibility.source = null }

    @Test fun freshRootClearsTheCacheBeforeReading() {
        val root = AccessibilityNodeInfo()
        val s = FakeService(root)
        TvAccessibility.source = { s }
        assertTrue(TvAccessibility.freshRoot() === root)
        assertEquals(listOf("clearCache", "root"), s.calls)
    }

    @Test fun withoutServiceThereIsNoRoot() {
        TvAccessibility.source = { null }
        assertEquals(null, TvAccessibility.freshRoot())
    }

    @Test fun belowApi33EachNodeIsReadAgain() {
        val s = FakeService(null)
        // Android 10 a 12 não têm clearCache: nada de chamar, e cada nó lido é relido no app (refresh, sem cache).
        assertFalse(TvAccessibility.forgetCache(s, sdk = 32))
        assertTrue(s.calls.isEmpty())
        val n = CountingNode()
        TvAccessibility.fresh(n, sdk = 32)
        assertEquals(1, n.refreshes)
        // Com o cache esquecido (33+), o nó já vem novo: nenhuma ida a mais ao app.
        assertTrue(TvAccessibility.forgetCache(s, sdk = 34))
        TvAccessibility.fresh(n, sdk = 34)
        assertEquals(1, n.refreshes)
    }

    @Test fun screenReadersUseTheFreshTree() {
        // Quem percorre a árvore sob pedido (MCP elementos_na_tela/tocar_elemento, ver_tela) não lê do cache do serviço.
        for (nome in listOf("McpPoder2.kt", "TextoTela.kt")) {
            val src = CodeSource.file(nome).readText()
            assertFalse("$nome ainda lê rootInActiveWindow direto (cache velho)", src.contains("rootInActiveWindow"))
            assertTrue("$nome deve usar TvAccessibility.freshRoot()", src.contains("TvAccessibility.freshRoot()"))
            // Abaixo da API 33 cada nó é relido (com teto de tempo e pulando o que sumiu): o percurso é o walkFresh.
            assertTrue("$nome deve percorrer com TvAccessibility.walkFresh (relê cada nó abaixo da API 33)",
                src.contains("TvAccessibility.walkFresh("))
            assertFalse("$nome tem um percurso próprio (ArrayDeque) em vez do walkFresh", src.contains("ArrayDeque<AccessibilityNodeInfo>"))
        }
        val conferencia = CodeSource.file("SofyScreenCheckTv.kt").readText()
        assertTrue(conferencia.contains("TvAccessibility.forgetCache(s)"))
        assertTrue("a conferência das telas relê cada nó abaixo da API 33", conferencia.contains("TvAccessibility.fresh(it, walk)"))
        // O pareamento NÃO esquece o cache: ele lê a tela das Configurações a cada 0,5-1,5 s na thread principal, e sem o
        // cache cada nó viraria uma chamada síncrona ao outro app (revisão 02/12/2026). Ele já assina os eventos de
        // conteúdo enquanto roda, então o cache dele se atualiza sozinho.
        for (nome in listOf("AutoPairing.kt", "PareamentoNaTv.kt"))
            assertFalse("$nome não deve limpar o cache a cada leitura", CodeSource.file(nome).readText().contains("TvAccessibility.forgetCache("))
    }

    /** Nó de mentira com filhos, texto e um refresh que diz se ele ainda existe no app. */
    private class TreeNode(
        val name: String, val kids: List<TreeNode> = emptyList(), val alive: Boolean = true, val onRefresh: () -> Unit = {},
    ) : AccessibilityNodeInfo() {
        var refreshes = 0
        override fun refresh(): Boolean { refreshes++; onRefresh(); return alive }
        override fun getChildCount(): Int = kids.size
        override fun getChild(index: Int): AccessibilityNodeInfo = kids[index]
        override fun getText(): CharSequence = name
        fun all(): List<TreeNode> = listOf(this) + kids.flatMap { it.all() }
    }

    private fun names(root: TreeNode, walk: TvAccessibility.Walk, max: Int = 100, visit: (AccessibilityNodeInfo) -> Boolean = { true }): List<String> {
        val out = ArrayList<String>()
        TvAccessibility.walkFresh(root, max, walk) { out += it.text.toString(); visit(it) }
        return out
    }

    @Test fun belowApi33AVanishedNodeIsSkippedWithItsChildren() {
        val gone = TreeNode("b", listOf(TreeNode("b1"), TreeNode("b2")), alive = false)
        val root = TreeNode("raiz", listOf(TreeNode("a", listOf(TreeNode("a1"))), gone, TreeNode("c")))
        assertEquals(listOf("raiz", "a", "c", "a1"), names(root, TvAccessibility.Walk(sdk = 32)))
        // Cada nó lido foi relido uma vez; os filhos do que sumiu nem foram pedidos ao app.
        assertEquals(1, gone.refreshes)
        assertEquals(0, gone.kids.sumOf { it.refreshes })
        assertEquals(null, TvAccessibility.fresh(TreeNode("x", alive = false), sdk = 32))
    }

    @Test fun api33AndUpNeverRefreshes() {
        val root = TreeNode("raiz", listOf(TreeNode("a", alive = false), TreeNode("b")))
        // Com o cache esquecido (clearCache), o nó já vem novo: nenhuma ida ao app, e nada é pulado por refresh.
        assertEquals(listOf("raiz", "a", "b"), names(root, TvAccessibility.Walk(sdk = 34)))
        assertEquals(0, root.all().sumOf { it.refreshes })
    }

    @Test fun visitFalseDoesNotGoDownAndMaxNodesStops() {
        val root = TreeNode("raiz", listOf(TreeNode("senha", listOf(TreeNode("dentro"))), TreeNode("c", listOf(TreeNode("c1")))))
        assertEquals(listOf("raiz", "senha", "c", "c1"), names(root, TvAccessibility.Walk(sdk = 32)) { it.text != "senha" })
        assertEquals(listOf("raiz", "senha"), names(root, TvAccessibility.Walk(sdk = 32), max = 2))
    }

    @Test fun afterTheTimeBudgetTheRestComesFromTheCache() {
        // Um app travado: cada refresh "leva" 1 s no relógio de mentira. Com 3 s de teto, só os 3 primeiros nós são
        // relidos; os outros ainda entram (do cache, sem ida ao app), inclusive um que no app já teria sumido.
        var agora = 0L
        var avisos = 0
        val budget = RefreshBudget(3_000L, clock = { agora }, onExhausted = { avisos++ })
        val kids = List(6) { TreeNode("n$it", alive = it != 4, onRefresh = { agora += 1_000 }) }
        val root = TreeNode("raiz", kids, onRefresh = { agora += 1_000 })
        val out = names(root, TvAccessibility.Walk(sdk = 32, budget = budget))
        assertEquals(listOf("raiz", "n0", "n1", "n2", "n3", "n4", "n5"), out)
        // raiz (1 s) + n0 (2 s) + n1 (3 s): dali em diante o teto estourou e ninguém mais foi relido.
        assertEquals(1, root.refreshes)
        assertEquals(listOf(1, 1, 0, 0, 0, 0), kids.map { it.refreshes })
        assertTrue(budget.exhausted)
        assertEquals("o log do teto sai uma vez só", 1, avisos)
    }

    @Test fun aRefreshErrorKeepsTheCachedNode() {
        val n = object : AccessibilityNodeInfo() { override fun refresh(): Boolean = throw IllegalStateException("app morreu") }
        assertTrue(TvAccessibility.Walk(sdk = 32).node(n) === n)
    }

    @Test fun crossAnnouncesFocusOnEveryStep() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val am = activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val shadowAm = Shadows.shadowOf(am)
        shadowAm.setEnabled(true)
        val cruz = HomeCruz(activity, Typeface.DEFAULT, Typeface.DEFAULT_BOLD)
        activity.setContentView(cruz, ViewGroup.LayoutParams(1920, 1080))
        fun item(id: String, nome: String) = HomeCruz.Item(id, nome, "", ColorDrawable(0), abrir = {})
        val cat = CruzLogica.Categoria.entries.first()
        cruz.definir(listOf(HomeCruz.Categoria(cat, "Assistir", ColorDrawable(0), listOf(item("a", "Primeiro"), item("b", "Segundo")))))
        assertTrue(cruz.requestFocus())
        assertTrue(cruz.contentDescription.toString(), cruz.contentDescription.toString().contains("Primeiro"))

        val antes = shadowAm.sentAccessibilityEvents.size
        cruz.onKeyDown(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT))
        val desc = cruz.contentDescription.toString()
        assertTrue(desc, desc.contains("Segundo"))
        // O leitor fala pelo foco de acessibilidade num filho virtual (A/B, sempre outro a cada passo): o nó dele já tem o
        // item novo e a cruz em si fica muda (03/12/2026, código do TalkBack da TV; ver HomeCruz.anunciar).
        val host = cruz.createAccessibilityNodeInfo()
        assertTrue("a cruz em si não fala", host.contentDescription.isNullOrEmpty())
        assertEquals(2, host.childCount)
        fun virtualDe(e: AccessibilityEvent) = ((android.view.accessibility.AccessibilityRecord::class.java.getMethod("getSourceNodeId").invoke(e) as Long) ushr 32).toInt()
        val novos = shadowAm.sentAccessibilityEvents.drop(antes)
        val focos = novos.filter { it.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED }
        assertEquals("eventos: " + novos.map { AccessibilityEvent.eventTypeToString(it.eventType) }, 1, focos.size)
        assertTrue(focos[0].contentDescription.toString().contains("Segundo"))
        val noFilho = cruz.accessibilityNodeProvider.createAccessibilityNodeInfo(virtualDe(focos[0]))!!
        assertTrue(noFilho.contentDescription.toString().contains("Segundo"))
        assertTrue(noFilho.isFocused && noFilho.isAccessibilityFocused)
        // Nada do que o TalkBack da TV descarta ou põe na fila: VIEW_FOCUSED, mudança de descrição, soltar o foco.
        assertFalse(novos.any { it.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED || it.eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED ||
            it.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUS_CLEARED })
        // O passo seguinte (de volta ao 1º) usa o OUTRO filho: o mesmo id em menos de 1 s o TalkBack descarta.
        val antes2 = shadowAm.sentAccessibilityEvents.size
        cruz.onKeyDown(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT))
        val focos2 = shadowAm.sentAccessibilityEvents.drop(antes2).filter { it.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED }
        assertEquals(1, focos2.size)
        assertTrue(focos2[0].contentDescription.toString().contains("Primeiro"))
        assertTrue("o id virtual alterna", virtualDe(focos2[0]) != virtualDe(focos[0]))
    }
}
