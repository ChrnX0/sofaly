package br.paulo.tvlauncher.mcp

import android.content.Context
import br.paulo.tvlauncher.resources.R

/**
 * De onde veio um pedido do catálogo da IA (refatoração G, 02/12/2026: era o ConfirmarIaActivity.nomeOrigem e o
 * BuscaActivity.ORIGEM, no :app; desceu para o pedido e a notificação dele não dependerem das telas).
 */
object AiOrigins {
    /** A busca e a voz da HOME (BuscaActivity.ORIGEM aponta para cá). */
    const val SEARCH = "busca"

    /**
     * De onde veio o pedido, em palavras da família ("Pedido de Claude", "Pedido de painel"). Antes o título dizia
     * "Pedido pelo painel (mcp)" para qualquer origem (teste na Sala, 15/11/2026).
     */
    fun label(ctx: Context, origin: String): String = when (origin) {
        "mcp", "claude" -> ctx.getString(R.string.ci_origem_claude)
        "painel" -> ctx.getString(R.string.ci_origem_painel)
        "link", "cena" -> ctx.getString(R.string.ci_origem_link)
        "celular", "app" -> ctx.getString(R.string.ci_origem_celular)
        "rotina" -> ctx.getString(R.string.ci_origem_rotina)
        else -> origin
    }
}
