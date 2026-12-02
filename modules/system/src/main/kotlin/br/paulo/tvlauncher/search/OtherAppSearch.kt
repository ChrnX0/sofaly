package br.paulo.tvlauncher.search

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * Ideia 14: a busca do próprio app (ACTION_SEARCH + SearchManager.QUERY, pacote fixo), e a do Google TV para o "Onde
 * assistir". Refatoração G, 02/12/2026: era BuscaActivity.procurarEm; desceu para o :system porque a ficha do filme
 * e os Addons também chamam, sem depender da tela da busca.
 */
object OtherAppSearch {
    private const val TAG = "TvLauncher.Busca"

    /** Abre a busca do app do [p] (ação e extra do pedido, pacote fixo). false se o app não atende. */
    fun open(ctx: Context, p: BuscaOutrosApps.Pedido): Boolean {
        check(BuscaOutrosApps.ACAO == Intent.ACTION_SEARCH && BuscaOutrosApps.ACAO_GLOBAL == SearchManager.INTENT_ACTION_GLOBAL_SEARCH &&
            BuscaOutrosApps.EXTRA_TERMO == SearchManager.QUERY)
        val i = Intent(p.acao).setPackage(p.destino.pacote).putExtra(p.extra, p.termo).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (i.resolveActivity(ctx.packageManager) == null) { Log.i(TAG, "sem ${p.acao} em ${p.destino.pacote}"); return false }
        return try { ctx.startActivity(i); true } catch (e: Exception) { Log.w(TAG, "busca em ${p.destino.pacote}: ${e.javaClass.simpleName}"); false }
    }
}
