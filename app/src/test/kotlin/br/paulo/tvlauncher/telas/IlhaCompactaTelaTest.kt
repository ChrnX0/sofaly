package br.paulo.tvlauncher.telas

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.CodeSource
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.home.chipsVivos
import br.paulo.tvlauncher.home.compactarSoIcone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * As duas correções da ilha do #787, medidas (Revisão, 01/12/2026: só a forma do funil estava coberta).
 * 1. Pílula da asa só com ícone mede 40 dp (era 56) e fica centrada; no "Tocando agora" a capa mantém o espaço até as barras.
 * 2. Quem muda o que aparece na ilha pede medida nova (o grupo do evento sumia e a pílula ficava com a largura velha).
 */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], qualifiers = "pt-w960dp-h540dp-land-television-xhdpi")
class IlhaCompactaTelaTest {
    private val ctx get() = org.robolectric.RuntimeEnvironment.getApplication()
    private fun dp(v: Int) = Estilo.dp(ctx, v)

    private fun medir(v: View): Int {
        v.measure(View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED), View.MeasureSpec.makeMeasureSpec(dp(40), View.MeasureSpec.EXACTLY))
        return v.measuredWidth
    }

    @Test fun despertadorSoIconeMede40dp() {
        val p = Estilo.pilula(ctx, android.graphics.drawable.ColorDrawable(0), vidro = false)
        p.addView(TextView(ctx).apply { text = "hoje 9:30"; visibility = View.GONE })
        assertEquals("antes: 14 + 20 + 8 + 14", dp(56), medir(p))
        compactarSoIcone(LinearLayout(ctx).apply { addView(p) })
        assertEquals(dp(40), medir(p))
        p.layout(0, 0, p.measuredWidth, p.measuredHeight)
        val icone = p.getChildAt(0)
        assertEquals("ícone centrado: folga igual dos dois lados", icone.left, p.width - icone.right)
        assertEquals(0, ((p.getChildAt(0) as ImageView).layoutParams as ViewGroup.MarginLayoutParams).marginEnd)
    }

    @Test fun tocandoAgoraMantemOEspacoEntreCapaEBarras() {
        val p = Estilo.pilula(ctx, null, vidro = false)
        val capa = ImageView(ctx)
        val barras = View(ctx)
        p.addView(capa, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginEnd = dp(8) })
        p.addView(barras, LinearLayout.LayoutParams(dp(11), dp(12)).apply { marginEnd = dp(8) })
        p.addView(TextView(ctx).apply { text = "Rádio"; visibility = View.GONE })
        compactarSoIcone(LinearLayout(ctx).apply { addView(p) })
        assertEquals(dp(8), (capa.layoutParams as ViewGroup.MarginLayoutParams).marginEnd)
        assertEquals("o último visível não sobra à direita", 0, (barras.layoutParams as ViewGroup.MarginLayoutParams).marginEnd)
        assertEquals(dp(10 + 18 + 8 + 11 + 10), medir(p))
    }

    @Test fun pilulaComTextoNaoMuda() {
        val p = Estilo.pilula(ctx, android.graphics.drawable.ColorDrawable(0), vidro = false)
        p.addView(TextView(ctx).apply { text = "21°" })
        val antes = p.paddingStart
        compactarSoIcone(LinearLayout(ctx).apply { addView(p) })
        assertEquals(antes, p.paddingStart)
    }

    /** Revisão do #832: o rolo da gaveta (HorizontalScrollView, focável de fábrica) escondia os chips de [chipsVivos]. */
    @Test fun chipsVivosPulamORoloEAchamOsChips() {
        fun chip(visivel: Boolean) = LinearLayout(ctx).apply { isFocusable = true; visibility = if (visivel) View.VISIBLE else View.GONE }
        val a = chip(true); val b = chip(true); val oculto = chip(false)
        val chips = LinearLayout(ctx).apply { addView(a); addView(oculto); addView(b) }
        val rolo = android.widget.HorizontalScrollView(ctx).apply { addView(chips) }   // focável, como nasce
        val gaveta = LinearLayout(ctx).apply { addView(rolo) }
        assertEquals("os chips visíveis, não o rolo", listOf<View>(a, b), chipsVivos(gaveta))
        a.visibility = View.GONE; b.visibility = View.GONE
        assertTrue("sem item vivo a lista é vazia (a ilha não pega foco)", chipsVivos(gaveta).isEmpty())
    }

    @Test fun mudancasNaIlhaPedemMedidaNova() {
        // A gaveta saiu para HomeIslandDrawer.kt, a atualização para HomeIslandUpdate.kt e as asas para HomeIslandWings.kt
        // (refatoração G, 08/12/2026): as partes da Ilha são lidas juntas.
        val l = listOf("HomeIsland.kt", "HomeIslandDrawer.kt", "HomeIslandDrawerChips.kt", "HomeIslandUpdate.kt", "HomeIslandWings.kt", "HomeIslandSignals.kt", "HomeIslandWingParts.kt", "HomeIslandGrow.kt").flatMap { CodeSource.file(it).readLines() }
        fun corpo(inicio: String): List<String> {
            val i = l.indexOfFirst { inicio in it }
            assertTrue("sumiu: $inicio", i >= 0)
            return l.subList(i, (i + 1 until l.size).firstOrNull { l[it].startsWith("}") } ?: l.size)
        }
        assertTrue("o grupo do evento muda e não pede medida", corpo("fun MainActivity.mostrarGrupoDoEvento()").any { "refazerIlhaDepois(" in it })
        assertTrue("o foco da faixa muda a ilha e não pede medida", corpo("internal fun MainActivity.montarAsas(").any { "refazerIlhaDepois(" in it })
        // Ilha selecionável (Paulo, 01/12/2026): os itens vivos moram na gaveta da ilha, não na asa, e o balão saiu.
        assertTrue("os itens vivos não saem da asa", corpo("internal fun MainActivity.montarAsas(").any { "montarGaveta(" in it })
        val gaveta = corpo("internal fun MainActivity.montarGaveta(")
        assertTrue("tocando agora e avisos não vão para a gaveta", gaveta.any { "tocando.capsula" in it && "avisos" in it })
        assertTrue("fechada, a gaveta deixa os chips pegarem foco", gaveta.any { "FOCUS_BLOCK_DESCENDANTS" in it })
        assertTrue("a gaveta não fica no centro", gaveta.any { "CENTER_HORIZONTAL" in it && "FrameLayout.LayoutParams" in it })
        assertTrue("a ilha pega foco sem item vivo", corpo("internal fun MainActivity.atualizarFocoDaIlha(").any { "tem && " in it })
        assertTrue("muitos chips não rolam (o foco parava num chip de largura 0)", gaveta.any { "HorizontalScrollView" in it })
        assertTrue("o rolo da gaveta fica focável e esconde os chips", gaveta.any { "isFocusable = false" in it })
        val abrir = corpo("internal fun MainActivity.abrirGaveta(")
        val i = abrir.indexOfFirst { "requestFocus()" in it }; val j = abrir.indexOfFirst { "isFocusable = false" in it }
        assertTrue("a pílula perde o focável antes de o chip ter o foco (a gaveta pisca e fecha)", i in 0 until j)
        assertTrue("reabrir no fade de fechar não conta como fechada", abrir.any { "gavetaFechada(g)" in it })
        assertTrue("o foco num chip não conta como topo no onPause", CodeSource.file("HomeResumePause.kt").readText().contains("|| naGaveta(f)"))
        assertTrue("o balão do foco voltou", l.none { "detalheNoBalao" in it || "balaoSegueOFoco" in it })
        // A montagem da cruz (com o ▲) mudou para HomeCrossBuild.kt na frente A da refatoração G (03/12/2026).
        assertTrue("▲ da cruz não abre a gaveta antes de focar o chip", "focarBotaoDaIlha(b)" in CodeSource.file("HomeCrossBuild.kt").readText())
        assertTrue("o clima não foi para a asa da direita", corpo("internal fun MainActivity.montarAsas(").let { c -> c.any { "txtTemp.parent" in it } && c.any { "direita.addView(bloco" in it } })
        assertTrue("o foco na gaveta não recolhe os outros chips", gaveta.any { "recolherChips(gaveta" in it })
        assertTrue("fechar a gaveta não devolve os chips ao que eram", corpo("internal fun MainActivity.fecharGaveta(").any { "restaurarChips(" in it })
        assertTrue("sumiu a dica de teclas na gaveta", l.none { "para ver os outros" in it })
        assertTrue("as asas não compactam os ícones", corpo("private fun MainActivity.asasSoIcones(").any { "compactarSoIcone(" in it })
    }
}
