package br.paulo.tvlauncher

import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import br.paulo.tvlauncher.observer.Falhas
import br.paulo.tvlauncher.observer.FalhasTv
import br.paulo.tvlauncher.observer.Placar
import br.paulo.tvlauncher.observer.VitaisLocais
import br.paulo.tvlauncher.resources.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/**
 * "Como esta TV está indo" de verdade (a PlacarActivity desenhando os cartões dela): o nó de cada cartão diz as palavras
 * e nenhum dos símbolos que só servem ao olho (caça de 03/12/2026). O "✓ no alvo" é lido "no alvo", o "! fora do alvo"
 * é lido "fora do alvo", o "—" de quem não tem medida não é lido (o "Ainda não medido" já diz) e o "▶ Liberar espaço" do
 * cartão de falha é lido "Liberar espaço".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt")
@ConscryptMode(ConscryptMode.Mode.OFF)
class PlacarNamesTest {

    private fun nomeNoNo(v: View): String? = v.createAccessibilityNodeInfo().let { (it.contentDescription ?: it.text)?.toString() }

    /** Os cartões (os que o OK aperta), na ordem da tela. */
    private fun cartoes(v: View, fora: MutableList<View> = ArrayList()): List<View> {
        if (v is LinearLayout && v.hasOnClickListeners()) fora += v
        if (v is ViewGroup) for (i in 0 until v.childCount) cartoes(v.getChildAt(i), fora)
        return fora
    }

    @Test fun cartoesDizemAsPalavrasSemOsSimbolos() {
        val a = Robolectric.buildActivity(PlacarActivity::class.java).setup().get()
        val linhas = listOf(
            Placar.Linha(Placar.Pilar.LIGA, Placar.Numero.Tempo(500), Placar.Numero.Tempo(1000), true, null),
            Placar.Linha(Placar.Pilar.AO_VIVO, Placar.Numero.Tempo(9000), Placar.Numero.Tempo(2000), false, null),
            Placar.Linha(Placar.Pilar.PLAYER, null, null, null, null),
        )
        val falha = Falhas.Tipo.DISCO_CHEIO
        // O desenhar() da própria tela, com medidas e uma falha conhecidas (a tela lê as da TV, que no teste não há).
        PlacarActivity::class.java.getDeclaredMethod("desenhar", List::class.java, VitaisLocais.Resumo::class.java, List::class.java)
            .apply { isAccessible = true }.invoke(a, linhas, null, listOf(falha))

        val d = PlacarActivity.decimal()
        fun alvo(ms: Long) = a.getString(R.string.elv_alvo, Placar.tempoTexto(ms, d))
        val esperado = listOf(
            listOf(FalhasTv.frase(a, falha), FalhasTv.causa(a, falha), FalhasTv.botao(a, falha)),
            listOf(a.getString(R.string.elv_pilar_liga), Placar.tempoTexto(500, d), alvo(1000), a.getString(R.string.elv_dentro)),
            listOf(a.getString(R.string.elv_pilar_ao_vivo), Placar.tempoTexto(9000, d), alvo(2000), a.getString(R.string.elv_fora)),
            listOf(a.getString(R.string.elv_pilar_player), a.getString(R.string.elv_nao_medido)),
        ).map { it.joinToString(", ") }
        assertEquals(esperado, cartoes(a.window.decorView).map { nomeNoNo(it) })
    }
}
