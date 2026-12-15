package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.panel.DestinoPainel
import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import br.paulo.tvlauncher.alarm.AgendaPerfis
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.AgendaPerfisTv

/**
 * A tela da agenda (Configurações > Família > Agenda da família). Cada linha é "14:00 · Segunda a sexta · Pedro"; OK
 * pergunta se apaga. "Adicionar" pergunta em 3 passos curtos: de quem, que dias, que hora. Abre atrás do PIN dos pais.
 */
class AgendaFamiliaActivity : Activity() {
    // Molde das telas de ajuste (ColumnsScreen; passada da Sala 27/11/2026: esta ainda era a coluna única esticada).
    // Uma seção só (o trilho some); cada troca com os dias à direita da linha. Cada [montar] refaz a tela.

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        montar()
    }

    private fun nomeDias(d: Int) = getString(when (d) {
        AgendaPerfis.TODOS -> R.string.agf_todos
        AgendaPerfis.UTEIS -> R.string.agf_uteis
        AgendaPerfis.FIM_DE_SEMANA -> R.string.agf_fds
        else -> R.string.agf_alguns
    })


    private fun montar() {
        val t = ColumnsScreen(this, getString(R.string.agf_titulo), getString(R.string.agf_sub))
        val coluna = t.section(getString(R.string.agf_titulo))
        val l = AgendaPerfisTv.lista(this)
        val add = Estilo.linhaOpcao(this, getString(R.string.agf_adicionar)).apply {
            setOnClickListener { if (l.size >= AgendaPerfis.MAX) aviso(getString(R.string.agf_cheia)) else escolherConta() }
        }
        t.describe(add) { ColumnsScreen.Info(null, getString(R.string.agf_adicionar), getString(R.string.agf_adicionar_det)) }
        coluna.addView(add, t.lpRow())
        for (e in l) {
            coluna.addView(Estilo.linhaOpcao(this, "${TimeText.minuteOfDay(e.minuto)} · ${Perfil.nome(this, e.conta)}", null,
                Estilo.valor(this, nomeDias(e.dias), seta = false)).apply {
                setOnClickListener {
                    CaixaTv(this@AgendaFamiliaActivity).setTitle(getString(R.string.agf_apagar))
                        .setMessage("${TimeText.minuteOfDay(e.minuto)} · ${Perfil.nome(this@AgendaFamiliaActivity, e.conta)} · ${nomeDias(e.dias)}")
                        .setNegativeButton(getString(R.string.cl_cancelar), null)
                        .setPositiveButton(getString(R.string.agf_apagar_sim)) { _, _ ->
                            AgendaPerfisTv.gravar(this@AgendaFamiliaActivity, AgendaPerfisTv.lista(this@AgendaFamiliaActivity) - e); montar()
                        }.show()
                }
            }, t.lpRow())
        }
        AjustarNoCelular.naColuna(this, t, coluna, DestinoPainel.AGENDA_FAMILIA, getString(R.string.agf_titulo))
        setContentView(t.root)
        t.start(add)
    }

    /** Uma caixa com uma lista de opções (passo do "Adicionar"). */
    private fun escolher(titulo: String, opcoes: List<String>, inicial: Int = 0, aoEscolher: (Int) -> Unit) {
        val lista = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(0, Estilo.dp(context, 8), 0, 0) }
        var caixa: android.app.Dialog? = null
        opcoes.forEachIndexed { i, t ->
            lista.addView(Estilo.linhaOpcao(this, t).apply { setOnClickListener { caixa?.dismiss(); aoEscolher(i) } }, lp())
        }
        val rolagem = ScrollView(this).apply { addView(lista); isVerticalScrollBarEnabled = false }
        caixa = CaixaTv(this).setTitle(titulo).setView(rolagem).setNegativeButton(getString(R.string.cl_cancelar), null).create()
        caixa.setOnShowListener { lista.getChildAt(inicial)?.requestFocus() }
        rolagem.layoutParams = ViewGroup.LayoutParams(-1, (resources.displayMetrics.heightPixels * 0.55f).toInt())
        caixa.show()
    }

    private fun escolherConta() {
        val contas = Perfil.perfis(this)
        if (contas.isEmpty()) { aviso(getString(R.string.agf_sem_contas)); return }
        escolher(getString(R.string.agf_quem), contas.map { Perfil.nome(this, it) }) { i -> escolherDias(contas[i]) }
    }

    private fun escolherDias(conta: String) {
        val dias = listOf(AgendaPerfis.TODOS, AgendaPerfis.UTEIS, AgendaPerfis.FIM_DE_SEMANA)
        escolher(getString(R.string.agf_dias), dias.map(::nomeDias)) { i -> escolherHora(conta, dias[i]) }
    }

    private fun escolherHora(conta: String, dias: Int) {
        val h = AgendaPerfis.HORARIOS
        escolher(getString(R.string.agf_hora), h.map(TimeText::minuteOfDay), inicial = h.indexOf(14 * 60)) { i ->
            AgendaPerfisTv.gravar(this, AgendaPerfisTv.lista(this) + AgendaPerfis.Entrada(conta, dias, h[i]))
            montar()
        }
    }

    private fun aviso(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()
    private fun lp() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = Estilo.dp(this@AgendaFamiliaActivity, 8) }
}
