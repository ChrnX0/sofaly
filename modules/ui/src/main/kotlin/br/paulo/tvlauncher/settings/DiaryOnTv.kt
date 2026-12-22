package br.paulo.tvlauncher.settings

import android.app.Activity
import android.content.Context
import br.paulo.tvlauncher.CaixaTv
import br.paulo.tvlauncher.Retrospectiva
import br.paulo.tvlauncher.family.Diario
import br.paulo.tvlauncher.family.DiarioRegras
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.resources.R

/*
 * O diário da TV (quem mexeu nela, pelo painel, pelo Claude, pelo adb ou aqui), o webhook dele e a retrospectiva da semana,
 * na TV (21/12/2026). Porquê: a TV mostrava só os três últimos acessos. Como: os mesmos dados do painel ([Diario],
 * [Retrospectiva]); o diário diz o que a casa faz, então abre com PIN.
 */

private const val HORAS = 7 * 24
private const val LINHAS = 60

private fun Activity.nomeDaOrigem(o: String): String = when (o) {
    "painel" -> getString(R.string.tvp_painel)
    "claude" -> "Claude"
    else -> if (o == "tv") "TV" else o
}

/** Os últimos acontecimentos (OK mostra inteiro) e, no alto, o webhook. */
internal fun Activity.diarioNaTv() {
    val app = applicationContext
    val titulo = getString(R.string.tvp_diario)
    foraDaTela({
        val l = Diario.ler(app, HORAS)
        val itens = (0 until l.length()).mapNotNull { l.optJSONObject(it) }.sortedByDescending { it.optLong("quando") }.take(LINHAS)
        itens to Diario.webhook(app).isNotEmpty()
    }) { r ->
        val (itens, comWebhook) = r ?: return@foraDaTela
        listaNaTv(titulo, listOf(OpcaoTv(getString(R.string.tvp_webhook), getString(if (comWebhook) R.string.emd_ligado else R.string.emp_modo_desligado)) { webhookDoDiarioNaTv() }) +
            itens.map { e ->
                val detalhe = listOf(dataEHora(e.optLong("quando")), nomeDaOrigem(e.optText("origem")), e.optText("resultado")).filter { it.isNotEmpty() }.joinToString(" · ")
                OpcaoTv(e.optText("acao"), detalhe) {
                    CaixaTv(this).setTitle(titulo).setMessage(e.optText("acao") + "\n\n" + detalhe)
                        .setPositiveButton(getString(android.R.string.ok)) { _, _ -> diarioNaTv() }.setOnCancelListener { diarioNaTv() }.show()
                }
            }, mensagem = getString(R.string.tvp_diario_vazio).takeIf { itens.isEmpty() })
    }
}

private fun Activity.webhookDoDiarioNaTv(foco: Int = 0) {
    val app = applicationContext
    val titulo = getString(R.string.tvp_webhook)
    foraDaTela({ Diario.webhook(app) to Diario.origensWebhook(app) }) { r ->
        val (url, origens) = r ?: return@foraDaTela
        fun gravar(u: String, o: Set<String>, foco: Int) = gravarNaTv(titulo, depois = { webhookDoDiarioNaTv(foco) }) { c ->
            if (!Diario.definirWebhook(c, u, o)) return@gravarNaTv getString(R.string.tvp_endereco_invalido)
            PainelArmazem.registrar(c, REGISTRO_TV, "webhook do diário", if (u.isEmpty()) "desligado" else "definido")
            null
        }
        val opcoes = arrayListOf(OpcaoTv(getString(R.string.tvp_webhook_end), getString(if (url.isEmpty()) R.string.cl_nao_definido else R.string.tvp_webhook_guardado)) {
            // Endereço novo começa avisando de tudo; depois cada origem se desliga embaixo.
            textoNaTv(titulo, getString(R.string.tvp_webhook_end), max = 300, endereco = true) { gravar(it, origens.ifEmpty { DiarioRegras.ORIGENS.toSet() }, 0) }
        })
        if (url.isNotEmpty()) {
            DiarioRegras.ORIGENS.forEachIndexed { i, o ->
                val ligada = o in origens
                opcoes += OpcaoTv(nomeDaOrigem(o), getString(if (ligada) R.string.emd_ligado else R.string.emp_modo_desligado)) { gravar(url, if (ligada) origens - o else origens + o, i + 1) }
            }
            opcoes += OpcaoTv(getString(R.string.tvp_webhook_tirar)) { gravar("", emptySet(), 0) }
        }
        listaNaTv(titulo, opcoes, foco = foco)
    }
}

/**
 * A semana, no idioma da TV, com as datas que ela cobre. Lê o uso dos apps: fora da thread da tela.
 * 22/12/2026: mostra a guardada, a mesma da HOME. Antes media de novo a cada abertura, e a HOME dizia 30 h enquanto esta
 * caixa dizia 34 h (Sala). [medir] = a pessoa pediu os últimos 7 dias até agora; o resultado é guardado e vale para as duas.
 */
internal fun textoDaSemana(ctx: Context, medir: Boolean = false): String {
    val r = (if (medir) null else Retrospectiva.ultimaMedida(ctx)) ?: Retrospectiva.montar(ctx)
    val periodo = android.text.format.DateUtils.formatDateRange(ctx, r.desde, r.ate,
        android.text.format.DateUtils.FORMAT_SHOW_DATE or android.text.format.DateUtils.FORMAT_ABBREV_MONTH)
    val (a, b) = Retrospectiva.linhas(r, Retrospectiva.Frases(
        deTv = { ctx.getString(R.string.rt_de_tv, it) }, internet = { ctx.getString(R.string.rt_internet, it) },
        semQueda = ctx.getString(R.string.rt_sem_queda), quedas = { ctx.resources.getQuantityString(R.plurals.rt_quedas, it, it) }))
    return listOf(periodo, a, b).filter { it.isNotBlank() }.joinToString("\n")
}
