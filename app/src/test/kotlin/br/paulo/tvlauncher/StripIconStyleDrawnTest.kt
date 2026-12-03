package br.paulo.tvlauncher

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import br.paulo.tvlauncher.home.CruzLogica
import br.paulo.tvlauncher.home.HomeCruz
import br.paulo.tvlauncher.home.HomeLooks
import br.paulo.tvlauncher.home.IconeCruz
import br.paulo.tvlauncher.home.StripHome
import br.paulo.tvlauncher.home.StripLayer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Ícones da tela inicial" e "Trocar ícone" aparecem só onde o desenho escolhido chega à barra (revisão de 03/12/2026:
 * a regra dizia que o Azulejo usava o estilo escolhido, mas o StripLayer desenha sempre a peça das Configurações). Aqui
 * a expectativa sai do desenho de verdade: um card do Sofaly por estilo, em cada visual pronto e em cada combinação de
 * formato, card nosso e personalidade; o estilo vale se os cards não saem todos iguais.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@ConscryptMode(ConscryptMode.Mode.OFF)
class StripIconStyleDrawnTest {
    private val estilos = IconeCruz.Estilo.entries

    /** O estilo que o StripLayer desenha no card do Sofaly para cada escolha (na ordem de [estilos]). */
    private fun desenhados(o: StripHome.Options): List<IconeCruz.Estilo> {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val strip = StripLayer(act)
        act.setContentView(strip, ViewGroup.LayoutParams(1920, 1080))
        strip.opcoes = o
        val itens = estilos.map { e -> HomeCruz.Item("sofaly:${e.name}", "TV", "", IconeCruz(IconeCruz.Tipo.TV, e), abrir = {}) }
        val cat = HomeCruz.Categoria(CruzLogica.Categoria.entries.first(), "Assistir", ColorDrawable(0), itens)
        strip.mostrar(listOf(cat), 0, 0, focada = true, animar = false, direcao = 0)
        val achados = ArrayList<IconeCruz.Estilo>()
        fun andar(v: View) {
            ((v as? ImageView)?.drawable as? IconeCruz)?.takeIf { it.tipo == IconeCruz.Tipo.TV }?.let { achados += it.estilo }
            if (v is ViewGroup) for (i in 0 until v.childCount) andar(v.getChildAt(i))
        }
        andar(strip)
        assertEquals("um ícone por card em $o", estilos.size, achados.size)
        return achados
    }

    private fun conferir(o: StripHome.Options, rotulo: String) {
        val d = desenhados(o)
        val vale = d.toSet().size > 1
        assertEquals("$rotulo: o estilo escolhido muda o card? desenhados=$d", vale, o.iconStyleApplies)
        val simboloIgualLinha = d[IconeCruz.Estilo.SIMBOLO.ordinal] == d[IconeCruz.Estilo.LINHA.ordinal]
        assertEquals("$rotulo: Símbolo sai igual à Linha? desenhados=$d", vale && simboloIgualLinha, o.symbolLooksLikeLine)
        // Fora o Símbolo/Linha, cada escolha que o "Trocar ícone" oferece sai diferente.
        if (vale) {
            val oferecidos = StripHome.iconChoices(o, null)
            assertEquals("$rotulo: escolhas repetidas em $oferecidos", oferecidos.size, oferecidos.map { d[it.ordinal] }.toSet().size)
        }
    }

    @Test fun visuaisProntos() {
        for (l in HomeLooks.Look.entries) {
            val v = l.valores
            val o = StripHome.Options(
                format = StripHome.Format.entries[v.getValue(StripHome.KEY_FORMAT)],
                size = StripHome.Size.entries[v.getValue(StripHome.KEY_SIZE)],
                gap = StripHome.Gap.entries[v.getValue(StripHome.KEY_GAP)],
                corners = StripHome.Corners.entries[v.getValue(StripHome.KEY_CORNERS)],
                glass = v.getValue(StripHome.KEY_GLASS) == 1, name = v.getValue(StripHome.KEY_NAME) == 1,
                own = StripHome.Own.entries[v.getValue(StripHome.KEY_OWN)],
                mood = StripHome.Mood.entries[v.getValue(StripHome.KEY_MOOD)],
                worldAnim = StripHome.WorldAnim.entries[v.getValue(StripHome.KEY_WORLD_ANIM)],
            )
            conferir(o, l.name)
        }
    }

    @Test fun todasAsCombinacoes() {
        for (f in StripHome.Format.entries) for (own in StripHome.Own.entries) for (m in StripHome.Mood.entries)
            conferir(StripHome.DEFAULT.copy(format = f, own = own, mood = m), "$f/$own/$m")
    }
}
