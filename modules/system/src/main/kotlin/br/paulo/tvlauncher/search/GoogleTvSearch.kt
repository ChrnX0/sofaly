package br.paulo.tvlauncher.search

import android.content.Context

/**
 * A busca do Google TV (katniss) está instalada? (refatoração G, 02/12/2026: era BuscaActivity.temGoogleTv.) Desceu para
 * o :system porque a foto da rede de Sofys também pergunta, sem depender da tela da busca. Ela não é app de tela
 * inicial, então entra na lista de instalados à parte.
 */
object GoogleTvSearch {
    fun installed(ctx: Context): Boolean =
        runCatching { ctx.packageManager.getPackageInfo(BuscaOutrosApps.PACOTE_GOOGLE_TV, 0); true }.getOrDefault(false)
}
