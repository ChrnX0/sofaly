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
            assertTrue("$nome deve reler cada nó (TvAccessibility.fresh) abaixo da API 33", src.contains("TvAccessibility.fresh("))
        }
        assertTrue(CodeSource.file("SofyScreenCheckTv.kt").readText().contains("TvAccessibility.forgetCache(s)"))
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
        // O nó que a acessibilidade monta agora já tem o item novo (o app nunca guarda o nome velho).
        val info = cruz.createAccessibilityNodeInfo()
        assertTrue(info.contentDescription.toString().contains("Segundo"))
        assertTrue(info.isFocused)
        // E o passo manda TYPE_VIEW_FOCUSED da própria cruz (o foco do Android não sai dela).
        val novos = shadowAm.sentAccessibilityEvents.drop(antes)
        assertTrue("eventos: " + novos.map { AccessibilityEvent.eventTypeToString(it.eventType) },
            novos.any { it.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED })
    }
}
