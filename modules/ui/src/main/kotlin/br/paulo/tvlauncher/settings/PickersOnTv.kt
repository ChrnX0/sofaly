package br.paulo.tvlauncher.settings

import android.app.Activity
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.family.CuidarDeLonge
import br.paulo.tvlauncher.resources.R
import java.text.DateFormatSymbols

/**
 * Escolher hora, dias da semana e data só com as setas (21/12/2026). Porquê: o painel usa os campos de data e hora do
 * navegador; na TV digitar "25/12/1980" no teclado da tela é lento e erra. Para quê: as listas da casa
 * (ConfigOnTvLists.kt) e os lembretes do Cuidar de longe se preenchem com OK. Como: uma lista curta por passo
 * (reconhecer em vez de lembrar), já focada no valor atual.
 */
object PickersOnTv {
    /** Passo dos minutos na lista. Um minuto fora do passo, gravado pelo celular, entra na lista para não se perder. */
    const val PASSO_MIN = 5

    fun minutos(atual: Int?): List<Int> = ((0 until 60 step PASSO_MIN) + listOfNotNull(atual?.takeIf { it in 0..59 })).distinct().sorted()

    /** Quantos dias o [mes] (1 a 12) tem; sem [ano], fevereiro tem 29 (aniversário de 29/02 vale). */
    fun diasDoMes(mes: Int, ano: Int?): Int = java.time.YearMonth.of(ano ?: 2000, mes).lengthOfMonth()

    /** Liga ou desliga o dia [i] (0 = domingo) no conjunto de bits. */
    fun alternarDia(dias: Int, i: Int): Int = dias xor (1 shl i)

    fun nomeDias(a: Activity, dias: Int): String = when (dias) {
        CuidarDeLonge.TODO_DIA -> a.getString(R.string.agf_todos)
        UTEIS -> a.getString(R.string.agf_uteis)
        FIM_DE_SEMANA -> a.getString(R.string.agf_fds)
        else -> DateFormatSymbols.getInstance().shortWeekdays.let { n ->   // n[1] = domingo
            (0..6).filter { dias and (1 shl it) != 0 }.joinToString(", ") { n[it + 1] }
        }
    }

    const val UTEIS = 0b0111110
    const val FIM_DE_SEMANA = 0b1000001
}

/** Hora e depois minuto. [diaTodo] põe "O dia todo" no topo, que devolve null; [atual] = minuto do dia já gravado. */
internal fun Activity.horaNaTv(atual: Int?, diaTodo: Boolean = false, aoEscolher: (Int?) -> Unit) {
    val extra = if (diaTodo) 1 else 0
    val horas = (0..23).map { TimeText.minuteOfDay(it * 60) }
    val foco = if (atual != null) atual / 60 + extra else if (diaTodo) 0 else 8
    Estilo.lista(this, getString(R.string.agf_hora), (if (diaTodo) listOf(getString(R.string.tvl_dia_todo)) else emptyList()) + horas,
        focoInicial = foco) { i ->
        if (diaTodo && i == 0) { aoEscolher(null); return@lista }
        val h = i - extra
        val minutos = PickersOnTv.minutos(atual?.rem(60))
        Estilo.lista(this, getString(R.string.agf_hora), minutos.map { TimeText.minuteOfDay(h * 60 + it) },
            focoInicial = minutos.indexOf(atual?.rem(60) ?: 0).coerceAtLeast(0)) { m -> aoEscolher(h * 60 + minutos[m]) }
    }
}

/** Dias da semana em bits de domingo (1) a sábado (64): os três jeitos comuns, ou um a um. */
internal fun Activity.diasNaTv(atual: Int = CuidarDeLonge.TODO_DIA, aoEscolher: (Int) -> Unit) {
    val prontos = listOf(CuidarDeLonge.TODO_DIA, PickersOnTv.UTEIS, PickersOnTv.FIM_DE_SEMANA)
    Estilo.lista(this, getString(R.string.agf_dias), prontos.map { PickersOnTv.nomeDias(this, it) } + getString(R.string.agf_alguns),
        focoInicial = prontos.indexOf(atual).let { if (it < 0) prontos.size else it }) { i ->
        if (i < prontos.size) aoEscolher(prontos[i]) else diasUmAUm(if (atual in prontos) 0 else atual, 0, aoEscolher)
    }
}

/** OK marca e desmarca (a lista reabre no mesmo dia); "Salvar", no fim, confirma. Sem nenhum dia, "Salvar" não sai. */
private fun Activity.diasUmAUm(dias: Int, foco: Int, aoEscolher: (Int) -> Unit) {
    val nomes = DateFormatSymbols.getInstance().weekdays
    Estilo.lista(this, getString(R.string.agf_dias), (1..7).map { nomes[it] } + getString(R.string.rot_salvar),
        marcadas = (0..6).filter { dias and (1 shl it) != 0 }, focoInicial = foco, entrar = false, separarUltimo = true) { i ->
        when {
            i < 7 -> diasUmAUm(PickersOnTv.alternarDia(dias, i), i, aoEscolher)
            dias == 0 -> diasUmAUm(dias, 0, aoEscolher)
            else -> aoEscolher(dias)
        }
    }
}

/** Mês e depois dia. [ano] null = data que se repete todo ano. */
internal fun Activity.diaEMesNaTv(ano: Int?, mesAtual: Int, diaAtual: Int, aoEscolher: (dia: Int, mes: Int) -> Unit) {
    val meses = java.time.Month.entries.map { it.getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, java.util.Locale.getDefault()) }
    Estilo.lista(this, getString(R.string.tvl_mes), meses, focoInicial = mesAtual - 1) { m ->
        val total = PickersOnTv.diasDoMes(m + 1, ano)
        Estilo.lista(this, getString(R.string.tvl_dia), (1..total).map { it.toString() },
            focoInicial = diaAtual.coerceIn(1, total) - 1) { d -> aoEscolher(d + 1, m + 1) }
    }
}
