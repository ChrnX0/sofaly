package br.paulo.tvlauncher.player

import android.app.Activity
import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.resources.R
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * A faixa "o servidor da sua lista não responde" das telas de TV, Séries e Filmes (07/12/2026): a lista da conta não baixa
 * mais (provedor fora do ar, endereço que mudou) e a tela só mostrava o cache velho, sem dizer por quê. A faixa diz o
 * que aconteceu, desde quando e o que fazer, e leva a Gerenciar contas. Quem decide é [ServidorSaude]; aqui só o desenho
 * e o texto. A faixa só aparece com o aviso; sem ele fica GONE e não ocupa lugar nem foco.
 */
object FaixaServidorFora {
    const val TAG = "faixa_servidor_fora"

    /** O texto para a pessoa: o que houve, desde quando, o que fazer e a dica dos servidores reserva. */
    fun texto(ctx: Context, a: ServidorSaude.Aviso, locale: Locale = Locale.getDefault()): String {
        val data = DateFormat.getDateInstance(DateFormat.SHORT, locale).format(Date(a.desde))
        val base = ctx.getString(
            if (a.causa == ServidorSaude.Causa.NOME_NAO_RESOLVE) R.string.iptv_fora_dns else R.string.iptv_fora_sem_resposta, a.conta, data)
        val dica = ctx.getString(if (a.reservas > 0) R.string.iptv_fora_reservas_sim else R.string.iptv_fora_reservas_nenhum)
        return "$base $dica"
    }

    /** O texto de todos os avisos: o da conta mais antiga e "+N" se há outras contas fora. */
    fun textoDe(ctx: Context, avisos: List<ServidorSaude.Aviso>): String? =
        avisos.firstOrNull()?.let { texto(ctx, it) + if (avisos.size > 1) "  +${avisos.size - 1}" else "" }

    /** Contas (aba TV e filmes das Configurações); com [fonteId], já na troca de endereço daquela conta. */
    fun abrirContas(act: Activity, fonteId: String? = null) {
        val i = TvScreens.intent(act, TvScreens.CONFIG).putExtra(TvScreens.CONFIG_EXTRA_TAB, TvScreens.CONFIG_TAB_ACCOUNT)
        if (fonteId != null) i.putExtra(TvScreens.CONFIG_EXTRA_TROCAR_CONTA, fonteId)
        act.startActivity(i)
    }

    /** A faixa vazia e escondida; [mostrar] a preenche. O botão é focável (o controle chega nele), o texto não. */
    fun nova(act: Activity): LinearLayout = LinearLayout(act).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        tag = TAG
        background = Estilo.caixa(act)
        setPaddingRelative(Estilo.dp(act, Estilo.E3), Estilo.dp(act, Estilo.E1), Estilo.dp(act, Estilo.E1), Estilo.dp(act, Estilo.E1))
        val t = Estilo.texto(act, Estilo.Papel.CORPO).apply { setTextColor(Estilo.TEXTO); maxLines = 3; tag = "texto" }
        addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        val b = Estilo.botao(act, act.getString(R.string.cl_trocar_endereco), primario = false).apply {
            tag = "botao"
            setOnClickListener { abrirContas(act, it.getTag(R.id.faixa_conta) as? String) }
        }
        addView(b, LinearLayout.LayoutParams(-2, -2).apply { marginStart = Estilo.dp(act, Estilo.E2) })
    }

    /** Mostra os avisos na faixa (ou esconde, se não há). Na thread da tela. */
    fun mostrar(faixa: LinearLayout, avisos: List<ServidorSaude.Aviso>) {
        val texto = textoDe(faixa.context, avisos)
        if (texto == null) { faixa.visibility = View.GONE; return }
        (faixa.findViewWithTag<View>("texto") as? TextView)?.text = texto
        faixa.findViewWithTag<View>("botao")?.setTag(R.id.faixa_conta, avisos.first().fonteId)   // o botão leva à conta mais antiga fora do ar
        faixa.visibility = View.VISIBLE
    }
}
