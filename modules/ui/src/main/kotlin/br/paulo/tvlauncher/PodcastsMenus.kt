package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.listen.PodcastAssuntos
import br.paulo.tvlauncher.listen.PodcastFeed
import br.paulo.tvlauncher.listen.Podcasts

// Menus de OK segurado da tela Podcasts (episódio, podcast seguido, resultado da busca), fora de PodcastsActivity.kt
// na fase 5 da refatoração G.

internal fun PodcastsActivity.menuEpisodio(feed: String, ep: PodcastFeed.Episodio) {
    val p = posicoes[Podcasts.chave(feed, ep.guid)]
    val ouvido = p?.ouvido == true
    val nome = nomeDe(feed)
    val opcoes = listOf(getString(R.string.pod_do_comeco), getString(if (ouvido) R.string.pod_marcar_nao else R.string.pod_marcar_ouvido)) +
        (if (aberto == null) listOf(getString(R.string.ouv_ver_podcast)) else emptyList())
    Estilo.lista(this, ep.titulo, opcoes) { i ->
        if (i == 0) { tocar(feed, ep, doComeco = true); return@lista }
        if (i == 2) { abrir(feed); return@lista }
        val app = applicationContext
        val dur = ep.duracaoS * 1000L
        // Desmarcar = começa do zero de novo (sai de "ouvido" e de "Continuar").
        val nova = Podcasts.Posicao(feed, ep.guid, if (ouvido) 0 else maxOf(dur, 1), dur, !ouvido, System.currentTimeMillis(), ep.titulo, nome)
        // Marcar o que está tocando: para antes (a gravação do parar entra na fila antes), senão a gravação periódica
        // de 15 s gravava "ms > 0, não ouvido" por cima e a marca sumia.
        OuvirServico.instancia?.let { s -> s.episodio?.let { if (it.feed == feed && it.ep.guid == ep.guid) s.parar() } }
        Podcasts.naFila {
            // guardar() não tira o "ouvido" sozinho: para desmarcar, grava a posição nova por cima.
            Podcasts.editarPosicoes(app) { m -> LinkedHashMap(m).apply { this[Podcasts.chave(feed, ep.guid)] = nova } }
            runOnUiThread { recarregar() }
        }
    }
}

internal fun PodcastsActivity.menuPodcast(a: Podcasts.Assinatura) {
    // "Parecidos: Humor" abre a lista daquele assunto (opção C, 21/11/2026): descobrir a partir do que já gosta.
    val temas = PodcastAssuntos.de(feeds[a.url]?.categorias.orEmpty()).take(2)
    val opcoes = listOf(getString(R.string.pod_abrir)) + temas.map { getString(R.string.pod_parecidos, nomeAssunto(it)) } +
        getString(R.string.pod_remover)
    Estilo.lista(this, a.titulo, opcoes) { i ->
        when {
            i == 0 -> abrir(a.url)
            i <= temas.size -> abrirAssunto(temas[i - 1])
            else -> remover(a)
        }
    }
}

/** Segurar OK num resultado: abrir (ou seguir) e os parecidos pelos assuntos dele. */
internal fun PodcastsActivity.menuParecidos(titulo: String, temas: List<PodcastAssuntos.Assunto>, seguido: Boolean, url: String) {
    val t = temas.take(2)
    Estilo.lista(this, titulo, listOf(getString(if (seguido) R.string.pod_abrir else R.string.pod_adicionar)) +
        t.map { getString(R.string.pod_parecidos, nomeAssunto(it)) }) { i ->
        if (i == 0) { if (seguido) abrir(url) else adicionar(url) } else abrirAssunto(t[i - 1])
    }
}
