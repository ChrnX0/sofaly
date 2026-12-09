package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.player.ServicosFilmes.Servico
import br.paulo.tvlauncher.player.SincronizarFilmes.Item
import br.paulo.tvlauncher.player.SincronizarFilmes.ListaFora
import java.io.File
import org.json.JSONObject

/**
 * As listas de fora escolhidas pelo dono (categorias em LISTAS): quais existem no Trakt e no MDBList, os itens de cada
 * uma (files/player/listas_fora/<serviço>_<id>.json, 12 h de validade) e a limpeza das que saíram. Saiu da
 * ServicosSync.kt na fase 5 da refatoração G (09/12/2026), sem mudar comportamento; quem chama continua usando
 * os nomes de [ServicosSync].
 */
internal object ServicosSyncLists {
    private const val PASTA_LISTAS = "listas_fora"
    private const val VALIDADE_LISTA_MS = 12 * 3_600_000L

    /** As listas que o dono pode escolher: as dele e as curtidas no Trakt; as dele, curtidas e as mais populares no MDBList. Bloqueia (rede). */
    fun disponiveis(ctx: Context): List<ListaFora> {
        val r = ArrayList<ListaFora>()
        if (ServicosContas.conta(ctx, Servico.TRAKT) != null && ServicosContas.disponivel(Servico.TRAKT)) runCatching {
            ServicosSync.chamar(ctx, Servico.TRAKT, "/users/me/lists").takeIf { it.codigo in 200..299 }?.let { r += SincronizarFilmes.traktLerListas(it.corpo) }
            ServicosSync.chamar(ctx, Servico.TRAKT, "/users/me/likes/lists", extra = "limit=50").takeIf { it.codigo in 200..299 }?.let { r += SincronizarFilmes.traktLerCurtidas(it.corpo) }
        }
        ServicosContas.chaveMdblist(ctx)?.let { k ->
            for (c in listOf("/lists/user", "/lists/liked", "/lists/top")) runCatching {
                val x = ServicosContas.pedir("${ServicosFilmes.MDBLIST_API}$c?apikey=${java.net.URLEncoder.encode(k, "UTF-8")}" +
                    (if (c == "/lists/top") "&limit=30" else ""), mapOf("User-Agent" to ServicosFilmes.agente(ServicosSync.versao)))
                if (x.codigo in 200..299) r += SincronizarFilmes.mdblistLerListas(x.corpo)
            }
        }
        return r.distinctBy { it.chave }
    }

    private fun arquivoLista(ctx: Context, l: ListaFora) = File(File(PlayerArmazem.pasta(ctx), PASTA_LISTAS).apply { mkdirs() }, "${l.servico}_${l.id}.json")

    /** Os itens de uma lista escolhida: do disco se tiver menos de 12 h; senão da rede (bloqueia). Vazio se falhar. */
    fun itens(ctx: Context, l: ListaFora, forcar: Boolean = false): List<Item> {
        val arq = arquivoLista(ctx, l)
        val doDisco = runCatching { JSONObject(arq.readText()) }.getOrNull()
        val emDia = doDisco != null && System.currentTimeMillis() - doDisco.optLong("em") in 0 until VALIDADE_LISTA_MS
        if (emDia && !forcar) return SincronizarFilmes.itensDeJson(doDisco!!.optJSONArray("itens"))
        val novos = runCatching { buscarItens(ctx, l) }.getOrNull()
        if (novos == null) return SincronizarFilmes.itensDeJson(doDisco?.optJSONArray("itens"))   // sem rede: o de antes
        runCatching {
            val tmp = File(arq.path + ".tmp")
            tmp.writeText(JSONObject().put("em", System.currentTimeMillis()).put("itens", SincronizarFilmes.itensParaJson(novos)).toString())
            tmp.renameTo(arq)
        }
        return novos
    }

    /** Só os do disco (sem rede): para a tela desenhar já. */
    fun guardados(ctx: Context, l: ListaFora): List<Item> =
        runCatching { SincronizarFilmes.itensDeJson(JSONObject(arquivoLista(ctx, l).readText()).optJSONArray("itens")) }.getOrDefault(emptyList())

    private fun buscarItens(ctx: Context, l: ListaFora): List<Item>? = when (l.servico) {
        "trakt" -> {
            val dono = l.dono.takeIf { it.matches(Regex("[A-Za-z0-9_.-]{1,60}")) } ?: "me"
            ServicosSync.chamar(ctx, Servico.TRAKT, "/users/$dono/lists/${l.id}/items/movie,show").takeIf { it.codigo in 200..299 }
                ?.let { SincronizarFilmes.traktLerItens(it.corpo) }   // ilegível: null, fica a lista guardada
        }
        "mdblist" -> ServicosContas.chaveMdblist(ctx)?.let { k ->
            ServicosContas.pedir("${ServicosFilmes.MDBLIST_API}/lists/${l.id}/items?limit=1000&apikey=${java.net.URLEncoder.encode(k, "UTF-8")}",
                mapOf("User-Agent" to ServicosFilmes.agente(ServicosSync.versao))).takeIf { it.codigo in 200..299 }?.let { SincronizarFilmes.mdblistLerItens(it.corpo) }
        }
        else -> null
    }

    /** Apagar os arquivos de listas que não estão mais escolhidas. */
    fun limpar(ctx: Context) {
        val manter = ServicosSync.listas(ctx).map { "${it.servico}_${it.id}.json" }.toSet()
        File(PlayerArmazem.pasta(ctx), PASTA_LISTAS).listFiles()?.forEach { if (it.name !in manter) it.delete() }
    }
}
