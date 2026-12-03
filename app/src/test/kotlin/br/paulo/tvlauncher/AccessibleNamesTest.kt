package br.paulo.tvlauncher

import android.app.Activity
import android.view.View
import android.widget.BaseAdapter
import android.widget.TextView
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * As peças que vinham com o nó de acessibilidade vazio na Sala (caça de 03/12/2026) dizem o nome no PRÓPRIO nó: cartão
 * das telas de leitura (Como esta TV está indo), botão da ficha de filme e série, linha de Assistir > Rede. A tela
 * inteira é conferida no NodeNamesScreenTest (-Ptelas); aqui, as peças, no teste de sempre.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class AccessibleNamesTest {
    private val a = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun nomeNoNo(v: View): String? = v.createAccessibilityNodeInfo().let { (it.contentDescription ?: it.text)?.toString() }

    @Test fun cartaoDaTelaDeLeituraDizTituloNumeroEEstado() {
        val tela = CardsScreen(a, "Como esta TV está indo")
        val c = tela.card()
        tela.name(c, "Liga e está pronta")
        tela.number(c, "0,6 s")
        tela.caption(c, "Meta: 1 s")
        tela.caption(c, "✓  Dentro do alvo").contentDescription = "Dentro do alvo"
        assertEquals("Liga e está pronta, 0,6 s, Meta: 1 s, Dentro do alvo", nomeNoNo(c))
    }

    @Test fun simboloSoltoForaDaLeituraNaoEntra() {
        val tela = CardsScreen(a, "Como esta TV está indo")
        val c = tela.card()
        tela.name(c, "TV ao vivo que não falha")
        tela.caption(c, "Ainda não medido")
        tela.caption(c, "—").importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        assertEquals("TV ao vivo que não falha, Ainda não medido", nomeNoNo(c))
    }

    @Test fun botoesDaFichaTemNome() {
        val rotulos = listOf(R.string.filmes_continuar, R.string.filmes_do_comeco, R.string.coluna_menu_tirar_continuar,
            R.string.trailer, R.string.onde_assistir_botao, R.string.series_sinopse_mais).map { a.getString(it) }
        val marcas = listOf("continuar", "comeco", "tirarcontinuar", "trailer", "onde", "sinopse")
        for ((r, m) in rotulos.zip(marcas)) {
            val b = FichaAcoes.acao(a, r, marca = m) {}
            assertEquals("ficha: $m", r.removePrefix("▶").trim(), nomeNoNo(b))
        }
        // Com o detalhe ("Continuar" + o ponto onde parou), os dois entram.
        assertEquals("Continuar, 16:48", nomeNoNo(FichaAcoes.acao(a, "Continuar", "16:48", marca = "continuar") {}))
    }

    @Test fun linhaDaListaComFichaDizTituloEExplicacao() {
        val q = ListWithSheet(a, "Rede", object : BaseAdapter() {
            override fun getCount() = 0
            override fun getItem(p: Int) = Any()
            override fun getItemId(p: Int) = 0L
            override fun getView(p: Int, v: View?, g: android.view.ViewGroup?) = View(a)
        }, {}) {}
        val linha = q.novaLinha(a, comValor = true)
        val textos = linha.getChildAt(1) as android.widget.LinearLayout
        (textos.getChildAt(0) as TextView).text = "Plex"
        (textos.getChildAt(1) as TextView).text = "Entra com um código"
        (linha.getChildAt(2) as TextView).visibility = View.GONE
        assertEquals("Plex, Entra com um código", nomeNoNo(linha))
        // Linha reciclada para outro item: o nome acompanha.
        (textos.getChildAt(0) as TextView).text = "Jellyfin"
        assertEquals("Jellyfin, Entra com um código", nomeNoNo(linha))
    }
}
