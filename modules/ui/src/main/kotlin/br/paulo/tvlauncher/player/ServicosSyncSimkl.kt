package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.ServicosFilmes.Servico
import br.paulo.tvlauncher.player.ServicosSync.Indice
import br.paulo.tvlauncher.player.ServicosSync.Mudou
import br.paulo.tvlauncher.player.SincronizarFilmes.Item
import br.paulo.tvlauncher.player.SincronizarFilmes.Opcoes
import br.paulo.tvlauncher.player.SincronizarFilmes.Tipo
import br.paulo.tvlauncher.player.SincronizarFilmes.Titulo
import java.io.File
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

// O Simkl da sincronização: a ida de Filmes e Séries ([simkl]) e a cópia local da biblioteca (files/player/
// simkl_biblioteca.json). Saiu da ServicosSync.kt na fase 5 da refatoração G (09/12/2026), sem mudar comportamento.

private const val ARQ_SIMKL = "simkl_biblioteca.json"

/**
 * O Simkl em duas partes, como pede o guia /sync deles (api.simkl.org/guides/sync):
 *  1. rede ([atualizarBibliotecaSimkl]): uma cópia local da biblioteca, posta em dia por /sync/activities + só o
 *     que mudou (date_from). Filmes e Séries usam a mesma cópia: abrir os dois em seguida faz UMA ida ao Simkl;
 *  2. aqui, sem rede para ler: a mescla dos Interesses, os vistos e as pausas saem da cópia. Só as escritas
 *     (pôr/tirar da lista, marcar visto) vão lá, e já entram na cópia.
 */
internal fun ServicosSync.simkl(ctx: Context, tipo: Tipo, catalogo: List<Titulo>, forcar: Boolean): Mudou {
    val s = Servico.SIMKL
    val o = opcoes(ctx, s)
    atualizarBibliotecaSimkl(ctx, s, o, forcar)
    var bib = lerBibliotecaSimkl(ctx) ?: return Mudou(false, false)
    val antesDasEscritas = bib
    val ind = Indice(catalogo)
    var mi = false; var mp = false; var tirou = false
    val enviar = SincronizarFilmes.podeEnviar(true, ModoVisita.ativo(ctx), bloqueado(ctx))
    val doTipo = bib.values.filter { it.item.tipo == tipo }
    if (o.interesses) {
        val remoto = doTipo.filter { it.status == "plantowatch" }.map { it.item }
        mi = aplicarInteresses(ctx, s, tipo, ind, remoto, enviar) { add, tirar ->
            val agora = System.currentTimeMillis()
            var addOk = emptyList<Item>(); var tirarOk = emptyList<Item>()
            val loteAdd = add.take(MAX_POR_ENVIO)
            if (loteAdd.isNotEmpty() && ok(chamar(ctx, s, "/sync/add-to-list", SincronizarFilmes.corpoItens(loteAdd, "plantowatch")))) {
                loteAdd.forEach { bib = SincronizarFilmes.simklMarcar(bib, it, "plantowatch", agora) }
                addOk = loteAdd
            }
            // O Simkl não tem "tirar da lista para ver" separado: /sync/history/remove tira o título da lista.
            val loteTirar = tirar.take(MAX_POR_ENVIO)
            if (loteTirar.isNotEmpty() && ok(chamar(ctx, s, "/sync/history/remove", SincronizarFilmes.corpoItens(loteTirar)))) {
                loteTirar.forEach { bib = SincronizarFilmes.simklMarcar(bib, it, null, agora) }
                tirarOk = loteTirar; tirou = true
            }
            addOk to tirarOk
        }
    }
    if (o.assistidos && tipo == Tipo.FILME) {
        val vistos = doTipo.filter { it.status == "completed" }.map { SincronizarFilmes.Visto(it.item, it.quandoMs) }
        val r = aplicarVistosFilmes(ctx, s, ind, vistos)
        mp = r.first || mp
        r.second.forEach { (item, q) -> bib = SincronizarFilmes.simklMarcar(bib, item, "completed", q) }
    }
    if (o.continuar) {
        val bruto = lerEstado(ctx).optText("pausas_${s.id}")
        val pausas = SincronizarFilmes.simklLerPausas(bruto).filter { it.item.tipo == tipo }
        mp = aplicarPausas(ctx, s, tipo, ind, pausas) || mp
    }
    if (bib !== antesDasEscritas) gravarBibliotecaSimkl(ctx, bib)
    // Tiramos algo: a foto passa a ter os removed_from_list novos (sem isso a próxima vez baixaria a lista de ids
    // por causa da nossa própria remoção). Ler /sync/activities não passa pela trava de escrita do Simkl.
    if (tirou) {
        val r = chamar(ctx, s, "/sync/activities")
        if (ok(r)) mudarEstado(ctx) { e ->
            val salva = mapa(e.optJSONObject("ativ_${s.id}"))
            if (salva.isNotEmpty()) e.put("ativ_${s.id}", JSONObject(SincronizarFilmes.simklFotoAposTirar(salva, SincronizarFilmes.simklLerAtividades(r.corpo)) as Map<*, *>))
        }
    }
    return Mudou(mi, mp)
}

internal fun ServicosSync.arquivoBibliotecaSimkl(ctx: Context) = File(PlayerArmazem.pasta(ctx), ARQ_SIMKL)

/** A cópia local da biblioteca do Simkl; null = ainda não houve a fase 1. */

internal fun ServicosSync.lerBibliotecaSimkl(ctx: Context): Map<String, SincronizarFilmes.EntradaSimkl>? = synchronized(trava) {
    val f = arquivoBibliotecaSimkl(ctx)
    if (!f.exists()) null else runCatching { SincronizarFilmes.simklBibliotecaDeJson(JSONArray(f.readText())) }.getOrNull()
}

private fun ServicosSync.gravarBibliotecaSimkl(ctx: Context, b: Map<String, SincronizarFilmes.EntradaSimkl>) = synchronized(trava) {
    runCatching {
        val f = arquivoBibliotecaSimkl(ctx)
        val tmp = File(f.path + ".tmp"); tmp.writeText(SincronizarFilmes.simklBibliotecaParaJson(b).toString()); tmp.renameTo(f)
    }
}

/**
 * Põe a cópia local em dia. No máximo uma ida a cada 20 min (Filmes e Séries juntos; "Sincronizar agora" fura, mas
 * não duas vezes no mesmo minuto). A foto de /sync/activities é lida ANTES de buscar e só é salva depois que
 * tudo deu certo (se algo falhar, a próxima vez pede o mesmo date_from de novo).
 */
private fun ServicosSync.atualizarBibliotecaSimkl(ctx: Context, s: Servico, o: Opcoes, forcar: Boolean) {
    val est = lerEstado(ctx)
    val agoraMs = System.currentTimeMillis()
    val ultima = est.optLong("rede_${s.id}", 0)
    val espera = if (forcar) 60_000L else SincronizarFilmes.INTERVALO_MS
    if (ultima in 1..agoraMs && ClockAge.of(ultima, agoraMs) < espera && lerBibliotecaSimkl(ctx) != null) return
    val antes = est.optJSONObject("ativ_${s.id}")?.let { mapa(it) }?.takeIf { it.isNotEmpty() }
    val r = chamar(ctx, s, "/sync/activities")
    if (!ok(r)) error("activities ${r.codigo}")
    val ativ = SincronizarFilmes.simklLerAtividades(r.corpo)
    // Sem o "all" a resposta é ilegível: parar aqui (seguir faria a fase 1 inteira de novo).
    if (ativ["all"] == null) error("activities ilegível")
    var bib = lerBibliotecaSimkl(ctx)
    val plano = SincronizarFilmes.simklPlano(antes, ativ, bib != null, o.continuar, est.has("pausas_${s.id}"))
    if (plano.completo) {
        // Fase 1: a biblioteca inteira, um tipo de cada vez, em sequência (nunca em paralelo).
        val tudo = ArrayList<SincronizarFilmes.EntradaSimkl>()
        for (t in listOf("movies", "shows", "anime")) tudo += lerTudoSimkl(ctx, s, "/sync/all-items/$t") ?: error("all-items $t")
        bib = SincronizarFilmes.simklMesclar(emptyMap(), tudo)
    } else {
        var b = bib ?: emptyMap()
        if (plano.conferirTirados) {
            val ids = chamar(ctx, s, "/sync/all-items", extra = "extended=simkl_ids_only")
            b = SincronizarFilmes.simklTirarSumidos(b, ids.takeIf { ok(it) }?.let { SincronizarFilmes.simklLerIds(it.corpo) } ?: error("ids ${ids.codigo}"))
        }
        plano.desde?.let { d ->
            // Fase 2: os três tipos numa chamada só, só o que mudou desde a foto.
            b = SincronizarFilmes.simklMesclar(b, lerTudoSimkl(ctx, s, "/sync/all-items", "date_from=" + URLEncoder.encode(d, "UTF-8")) ?: error("delta"))
        }
        bib = b
    }
    var pausas: String? = null
    var foto: Map<String, String> = ativ
    if (plano.pausas) {
        val p = chamar(ctx, s, "/sync/playback")
        if (ok(p)) pausas = p.corpo
        else foto = SincronizarFilmes.fotoSemAvancar(antes, foto, "movies.playback", "tv_shows.playback", "anime.playback")
    }
    if (plano.completo || plano.desde != null || plano.conferirTirados) gravarBibliotecaSimkl(ctx, bib)
    mudarEstado(ctx) { e ->
        e.put("ativ_${s.id}", JSONObject(foto as Map<*, *>)).put("rede_${s.id}", agoraMs)
        pausas?.let { e.put("pausas_${s.id}", it) }
        // Fotos por tipo do jeito antigo (antes de 18/11/2026): não servem mais.
        e.remove("ativ_${s.id}_${Tipo.FILME.name}"); e.remove("ativ_${s.id}_${Tipo.SERIE.name}")
    }
}

private fun ServicosSync.lerTudoSimkl(ctx: Context, s: Servico, caminho: String, extra: String = ""): List<SincronizarFilmes.EntradaSimkl>? {
    val r = chamar(ctx, s, caminho, extra = extra)
    return if (ok(r)) SincronizarFilmes.simklLerTodos(r.corpo) else null
}
