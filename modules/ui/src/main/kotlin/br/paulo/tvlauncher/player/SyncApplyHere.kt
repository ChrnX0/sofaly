package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.ServicosFilmes.Servico
import br.paulo.tvlauncher.player.ServicosSync.Indice
import br.paulo.tvlauncher.player.SincronizarFilmes.Ep
import br.paulo.tvlauncher.player.SincronizarFilmes.Item
import br.paulo.tvlauncher.player.SincronizarFilmes.Tipo
import org.json.JSONArray
import org.json.JSONObject

// "Aplicar aqui" do ServicosSync (fase 5 da refatoração G): o que vem de fora (Interesses, vistos, pausas,
// episódios) vira estado local. Mesmo objeto, só outro arquivo.

internal fun ServicosSync.idsLocaisInteresses(ctx: Context, tipo: Tipo, ind: Indice): Map<Int, String> {
    val r = LinkedHashMap<Int, String>()
    for (ch in PlayerArmazem.interesses(ctx, tipo == Tipo.SERIE)) tmdbDe(ctx, ch, ind)?.let { r.putIfAbsent(it, ch) }
    return r
}

/**
 * Interesses <-> watchlist pela mescla de três vias. [mandar] recebe o que pôr e tirar lá fora (já como itens com o
 * id TMDB). Devolve se os Interesses daqui mudaram.
 */
internal fun ServicosSync.aplicarInteresses(ctx: Context, s: Servico, tipo: Tipo, ind: Indice, remoto: List<Item>, enviar: Boolean,
                              mandar: (List<Item>, List<Item>) -> Pair<List<Item>, List<Item>>): Boolean {
    ind.ensinar(remoto)
    val local = idsLocaisInteresses(ctx, tipo, ind)
    val remotoIds = remoto.mapNotNull { it.ids.tmdb }.toSet()
    val chaveBase = "base_${s.id}_${tipo.name}"
    val base = conjunto(lerEstado(ctx).optJSONArray(chaveBase))
    val universo = ind.porId.keys + local.keys
    val m = SincronizarFilmes.mesclarInteresses(local.keys, remotoIds, base, enviar, universo)
    var baseNova = m.base
    if (enviar) {
        val porId = remoto.associateBy { it.ids.tmdb }
        fun item(id: Int) = porId[id] ?: Item(tipo, SincronizarFilmes.Ids(tmdb = id))
        val (addOk, tirarOk) = mandar(m.adicionarFora.map(::item), m.tirarFora.map(::item))
        baseNova = SincronizarFilmes.baseAposEnvio(m, addOk.mapNotNull { it.ids.tmdb }.toSet(), tirarOk.mapNotNull { it.ids.tmdb }.toSet())
    }
    // Os Interesses daqui: tira os que saíram, põe os novos (o mais novo primeiro, como quando se marca na TV).
    val tirar = (local.keys - m.local).mapNotNull { local[it] }.toSet()
    var mudou = false
    // Lê e grava sob a trava do PlayerArmazem: uma marcação feita na tela durante a sincronia não se perde.
    PlayerArmazem.mudarInteresses(ctx, tipo == Tipo.SERIE) { atuais ->
        val por = (m.local - local.keys).mapNotNull { ind.porId[it] }.filter { it !in atuais }
        val novos = LinkedHashSet<String>().apply { addAll(por); addAll(atuais - tirar) }
        mudou = novos != atuais
        if (mudou) LinkedHashSet(novos.take(Vod.MAX_INTERESSES)) else atuais
    }
    val finais = idsLocaisInteresses(ctx, tipo, ind).keys
    mudarEstado(ctx) { it.put(chaveBase, arranjo(baseNova)).put("local_${s.id}_${tipo.name}", arranjo(finais)) }
    return mudou
}

/**
 * Filmes vistos lá fora: marca concluído aqui (união); com "contar" ligado, sobe os concluídos daqui. Devolve se
 * mudou algo aqui e o que subiu (com a data), para a cópia local do Simkl já saber.
 */
internal fun ServicosSync.aplicarVistosFilmes(ctx: Context, s: Servico, ind: Indice, vistos: List<SincronizarFilmes.Visto>): Pair<Boolean, List<Pair<Item, Long>>> {
    ind.ensinar(vistos.map { it.item })
    val pos = PlayerArmazem.posicoes(ctx)
    val concluidosAqui = HashMap<Int, Pair<String, Long>>()
    for ((ch, p) in pos) if (Vod.finalizado(p)) ind.porChave[ch]?.let { concluidosAqui[it] = ch to p.quando }
    val remoto = vistos.mapNotNull { it.item.ids.tmdb }.toSet()
    var mudou = false
    val trazer = SincronizarFilmes.vistosParaTrazer(remoto, concluidosAqui.keys)
    for (v in vistos) {
        val id = v.item.ids.tmdb ?: continue
        if (id !in trazer) continue
        val ch = ind.porId[id] ?: continue
        if (Vod.finalizado(pos[ch])) continue
        val quando = v.quandoMs.takeIf { it > 0 } ?: System.currentTimeMillis()
        PlayerArmazem.mudarPosicoes(ctx) { Vod.marcarAssistido(it, ch, quando) }
        mudou = true
    }
    if (podeContar(ctx, s)) {
        val subir = SincronizarFilmes.vistosParaEnviar(concluidosAqui.keys, remoto).take(MAX_POR_ENVIO)
            .map { Item(Tipo.FILME, SincronizarFilmes.Ids(tmdb = it)) to (concluidosAqui[it]?.second ?: System.currentTimeMillis()) }
        if (subir.isNotEmpty() && ok(chamar(ctx, s, "/sync/history", SincronizarFilmes.corpoHistorico(subir)))) return mudou to subir
    }
    return mudou to emptyList()
}

/** Episódios vistos lá fora, por série (id TMDB): a ficha da série aplica quando abre (só ela conhece os episódios). */
internal fun ServicosSync.guardarEpisodiosVistos(ctx: Context, s: Servico, vistos: List<SincronizarFilmes.Visto>) {
    val o = JSONObject()
    for (v in vistos) {
        val id = v.item.ids.tmdb ?: continue
        if (v.eps.isEmpty()) continue
        o.put(id.toString(), JSONArray().apply { for (e in v.eps) put("${e.temporada}x${e.numero}") })
    }
    mudarEstado(ctx) { it.put("eps_${s.id}", o) }
}

/** Os episódios de uma série (id TMDB) vistos em qualquer conta ligada. */
fun ServicosSync.episodiosVistosFora(ctx: Context, tmdb: Int): Set<Ep> {
    val est = lerEstado(ctx)
    val r = HashSet<Ep>()
    for (s in listOf(Servico.TRAKT, Servico.SIMKL)) {
        if (!ativo(ctx, s) || !opcoes(ctx, s).assistidos) continue
        val a = est.optJSONObject("eps_${s.id}")?.optJSONArray(tmdb.toString()) ?: continue
        for (i in 0 until a.length()) a.optText(i).split('x').takeIf { it.size == 2 }?.let { p ->
            val t = p[0].toIntOrNull(); val n = p[1].toIntOrNull(); if (t != null && n != null) r += Ep(t, n)
        }
    }
    return r
}

/**
 * Pausas de outro aparelho. Com a duração daqui já conhecida (vídeo começado aqui antes), vira a posição na hora;
 * senão fica guardada e o player aplica ao abrir ([pausaDeFora]).
 */
internal fun ServicosSync.aplicarPausas(ctx: Context, s: Servico, tipo: Tipo, ind: Indice, pausas: List<SincronizarFilmes.Pausa>): Boolean {
    ind.ensinar(pausas.map { it.item })
    val guardar = JSONObject()
    var mudou = false
    for (p in pausas) {
        val id = p.item.ids.tmdb ?: continue
        val ep = p.ep   // cópia local: SincronizarFilmes mora no módulo :media
        val k = if (ep == null) "$id" else "$id:${ep.temporada}x${ep.numero}"
        guardar.put(k, JSONObject().put("p", p.progresso.toDouble()).put("q", p.quandoMs))
        if (tipo != Tipo.FILME) continue
        val ch = ind.porId[id] ?: continue
        val local = PlayerArmazem.posicoes(ctx)[ch]
        if (local == null || local.duracao <= 0 || !SincronizarFilmes.pausaVale(p, local, Vod.finalizado(local))) continue
        PlayerArmazem.definirPosicao(ctx, ch, Posicao(SincronizarFilmes.posicaoDaPausa(p.progresso, local.duracao), local.duracao, p.quandoMs))
        mudou = true
    }
    mudarEstado(ctx) { it.put("pausas_${s.id}_${tipo.name}", guardar) }
    return mudou
}

/** Uma pausa de fora para este vídeo (filme: [ep] null), se for mais nova que a posição daqui. Para o player. */
fun ServicosSync.pausaDeFora(ctx: Context, tmdb: Int, ep: Ep?, local: Posicao?): Float? {
    val est = lerEstado(ctx)
    val k = if (ep == null) "$tmdb" else "$tmdb:${ep.temporada}x${ep.numero}"
    val tipo = if (ep == null) Tipo.FILME else Tipo.SERIE
    var melhor: SincronizarFilmes.Pausa? = null
    for (s in listOf(Servico.TRAKT, Servico.SIMKL)) {
        if (!ativo(ctx, s) || !opcoes(ctx, s).continuar) continue
        val o = est.optJSONObject("pausas_${s.id}_${tipo.name}")?.optJSONObject(k) ?: continue
        val p = SincronizarFilmes.Pausa(Item(tipo, SincronizarFilmes.Ids(tmdb = tmdb)), ep, o.optDouble("p", 0.0).toFloat(), o.optLong("q", 0))
        if (melhor == null || p.quandoMs > melhor.quandoMs) melhor = p
    }
    return melhor?.takeIf { SincronizarFilmes.pausaVale(it, local, Vod.finalizado(local, ep != null)) }?.progresso
}
