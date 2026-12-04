package br.paulo.tvlauncher

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import br.paulo.tvlauncher.home.AllAppsScreen
import br.paulo.tvlauncher.home.AllAppsScreen.Card
import br.paulo.tvlauncher.home.AllAppsScreen.Kind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Todos os apps (Revisão na Sala, 04/12/2026): o foco que o leitor de tela via vinha VAZIO e o clique de acessibilidade em
 * "Nova pasta" era recusado. O cartão agora diz o nome no próprio nó, mesmo com o banner carregado (nome em GONE), e aceita
 * clique e clique longo, que chegam ao mesmo lugar do OK curto e do OK segurado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AllAppsAcessibilidadeTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val abriu = ArrayList<String>()
    private val segurou = ArrayList<String>()
    private val host = object : AllAppsScreen.Host {
        override fun open(card: Card) { abriu += card.pkg }
        override fun hold(card: Card) { segurou += card.pkg }
        override fun focused(card: Card) {}
        // Banner chega: o nome do cartão some (GONE) e o nó só teria a imagem.
        override fun loadBanner(card: Card, done: (android.graphics.drawable.Drawable?) -> Unit) { done(ColorDrawable(0xFF336699.toInt())) }
    }

    private fun cartoes(): Map<String, View> {
        val tela = AllAppsScreen(a, host)
        a.setContentView(tela, ViewGroup.LayoutParams(1920, 1080))
        val secao = AllAppsScreen.Section("Vídeo", 0xFFCE3D00.toInt(), listOf(
            Card("com.exemplo.video", "Vídeo Exemplo", Kind.APP, null),
            Card("com.exemplo.oculto", "App Escondido", Kind.HIDDEN, null),
            Card("+", "+ Nova pasta", Kind.NEW_FOLDER, null)))
        tela.show("3 apps", listOf(secao), null)
        ShadowLooper.idleMainLooper(1, TimeUnit.SECONDS)
        val achados = LinkedHashMap<String, View>()
        fun andar(v: View) {
            (v.tag as? Card)?.let { achados[it.name] = v }
            if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
        }
        andar(tela)
        return achados
    }

    private fun no(v: View): AccessibilityNodeInfo = v.createAccessibilityNodeInfo()

    @Test fun cartaoComBannerDizONomeNoProprioNo() {
        val c = cartoes()
        assertEquals("Vídeo Exemplo", no(c.getValue("Vídeo Exemplo")).contentDescription.toString())
        assertEquals("+ Nova pasta", no(c.getValue("+ Nova pasta")).contentDescription.toString())
    }

    @Test fun cartaoEscondidoDizOSeloDeEstado() {
        val nome = no(cartoes().getValue("App Escondido")).contentDescription.toString()
        assertTrue(nome, nome.startsWith("App Escondido, "))
    }

    @Test fun cliqueDeAcessibilidadeEmNovaPastaChegaAoHost() {
        val v = cartoes().getValue("+ Nova pasta")
        val n = no(v)
        assertTrue("o nó precisa anunciar o clique", n.isClickable && n.actionList.any { it.id == AccessibilityNodeInfo.ACTION_CLICK })
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK, null))
        assertEquals(listOf("+"), abriu)
    }

    @Test fun cliqueLongoDeAcessibilidadeChegaAoHold() {
        val v = cartoes().getValue("Vídeo Exemplo")
        assertTrue(v.performAccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, null))
        assertEquals(listOf("com.exemplo.video"), segurou)
        assertTrue(abriu.isEmpty())
    }
}
