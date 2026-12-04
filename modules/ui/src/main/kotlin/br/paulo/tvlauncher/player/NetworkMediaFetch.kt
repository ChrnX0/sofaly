package br.paulo.tvlauncher.player

import android.content.Context
import android.graphics.Bitmap
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.MidiaRedeActivity.Origem
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.image.SampleSize
import br.paulo.tvlauncher.input.LeitorNomes
import br.paulo.tvlauncher.panel.PainelArquivos
import br.paulo.tvlauncher.panel.PastaLocal
import br.paulo.tvlauncher.panel.Pastas
import br.paulo.tvlauncher.panel.Upnp
import br.paulo.tvlauncher.panel.WebDav

/**
 * A rede e a regra da tela "Rede" (MidiaRedeActivity): listar uma pasta de cada origem, ler os nomes dos vídeos,
 * baixar pôster e foto. Saiu da tela na refatoração G (04/12/2026) sem mudar nada; a tela só escolhe a thread e
 * desenha. Tudo aqui bloqueia: chamar fora da thread da tela. [device] é chamado só pelas origens que pedem o id da TV
 * (Jellyfin, Plex), como antes.
 */
internal object NetworkMediaFetch {
    /** O que tem na pasta [id] de [origem]. Lança o erro de cada servidor (a tela traduz com erroLegivel). */
    fun list(ctx: Context, origem: Origem, id: String, device: () -> String): List<Upnp.Entrada> = when (origem) {
        is Origem.Dlna -> Upnp.navegar(origem.s, id)
        is Origem.Pasta -> Pastas.listar(origem.c, id)
        is Origem.Local -> listLocal(ctx, origem.raiz, id)
        is Origem.Jelly -> Jellyfin.listar(origem.c, id, device())
        is Origem.PlexO -> Plex.listar(origem.c, id, device())
        is Origem.Dav -> WebDav.listar(origem.c, id)
        is Origem.Link -> FontesMidia.listarLink(origem.c)
    }

    /** Pasta do pendrive. Na 1ª vez pede ao nosso shell o "acesso a todos os arquivos". */
    fun listLocal(ctx: Context, raiz: java.io.File, caminho: String): List<Upnp.Entrada> {
        if (!PainelArquivos.garantirAcesso(ctx)) throw SecurityException("SEM_ACESSO_ARQUIVOS")
        require(Pastas.caminhoValido(caminho)) { "caminho inválido" }
        return PastaLocal(raiz).use { p ->
            Pastas.entradas(p.listar(caminho), caminho) { sub -> android.net.Uri.fromFile(java.io.File(raiz, sub)).toString() }
        }
    }

    /**
     * Elevação 8.2: vídeos de pasta (não Jellyfin/Plex, que já têm ficha) ganham título, temporada e episódio, e a
     * lista sai na ordem do catálogo quando algum nome foi lido. [pastas] = os nomes das pastas abertas até aqui.
     */
    fun readNames(origem: Origem, entradas: List<Upnp.Entrada>, pastas: List<String>): Pair<Map<Upnp.Entrada, LeitorNomes.Lido>, List<Upnp.Entrada>> {
        val lidos = entradas.takeUnless { origem is Origem.Jelly || origem is Origem.PlexO }
            ?.filter { !it.pasta && it.tipo == Upnp.Tipo.VIDEO }
            ?.mapNotNull { e -> LeitorNomes.ler(e.titulo, pastas).takeIf { CatalogoPasta.leuAlgo(e.titulo, it) }?.let { e to it } }?.toMap()
            ?: emptyMap()
        val ordem = if (lidos.isEmpty()) entradas else CatalogoPasta.ordenar(entradas, { e -> e.pasta }, { e -> lidos[e] })
        return lidos to ordem
    }

    /** Endereço e cabeçalhos do pôster [capa] de [origem]; null se a origem não tem pôster por endereço. */
    fun coverRequest(origem: Origem?, capa: String, device: () -> String): Http.Request? {
        // Pôster do TMDB (8.2): só o endereço montado por InfoExterna.urlPoster (https, image.tmdb.org).
        val (url, cabecalhos) = if (capa.startsWith("https://image.tmdb.org/t/p/")) capa to emptyMap<String, String>() else when (origem) {
            is Origem.Jelly -> origem.c.servidor + capa to mapOf("Authorization" to Jellyfin.cabecalho(device(), origem.c.token))
            is Origem.PlexO -> origem.c.servidor + capa to Plex.cabecalhos(device(), origem.c.token)
            is Origem.Dlna -> if (capa.startsWith("http://") || capa.startsWith("https://")) capa to emptyMap<String, String>() else null
            else -> null
        } ?: return null
        return Http.Request(url, headers = cabecalhos, connectMs = 4000, readMs = 10000, userAgent = null, redirects = Http.Redirects.None)
    }

    fun cover(origem: Origem?, capa: String, device: () -> String): Bitmap? {
        val req = coverRequest(origem, capa, device) ?: return null
        val bytes = downloadCapped(req, 5 * 1024 * 1024) ?: return null
        // Cobre 400x600 (potência de 2) e já sai do decodificador no tamanho exato que cobre 400x600: o cache de 12 MB
        // guardava pôsteres de até ~2x por lado.
        return Images.decodeSized("player/NetworkMediaFetch", bytes, SampleSize.Mode.BOTH_SIDES_HALF, 400, 600, exactTarget = true)
    }

    /** A foto [e] de [origem], reduzida para a tela; null se não deu. */
    fun photo(ctx: Context, origem: Origem?, e: Upnp.Entrada, device: () -> String): Bitmap? {
        val bytes = when (origem) {
            is Origem.Pasta -> Pastas.lerTudo(origem.c, e.id)
            is Origem.Local -> PastaLocal(origem.raiz).use { Pastas.lerTudo(it, e.id) }
            is Origem.Jelly -> downloadCapped(Http.Request("${origem.c.servidor}/Items/${e.id}/Images/Primary?maxWidth=1920",
                headers = mapOf("Authorization" to Jellyfin.cabecalho(device(), origem.c.token)),
                connectMs = 4000, readMs = 15000, userAgent = null))
            else -> {
                // Plex e WebDAV: o endereço de verdade (com token ou senha no cabeçalho) sai do FontesMidia.
                val t = FontesMidia.resolver(ctx, e.url ?: return null) ?: return null
                downloadCapped(Http.Request(t.url, headers = t.cabecalhos, connectMs = 4000, readMs = 15000, userAgent = null,
                    redirects = if (t.cabecalhos.isEmpty()) Http.Redirects.Follow else Http.Redirects.None))
            }
        }
        return shrink(bytes ?: return null)
    }

    /**
     * Lê a foto com teto de 30 MB (o mesmo do SMB) e só se a resposta for 2xx. Antes lia tudo sem limite: um servidor
     * da rede mandando um arquivo enorme derrubava o launcher por falta de memória (auditoria 10/11/2026, player-10).
     */
    fun downloadCapped(req: Http.Request, max: Int = 30 * 1024 * 1024): ByteArray? =
        br.paulo.tvlauncher.image.ImageCache.download(req, max)   // o caminho de rede único das imagens

    /** Reduz para caber na tela (1920 px): foto de câmera tem 4000+ px e estouraria a memória do processo. */
    fun shrink(bytes: ByteArray): Bitmap? {
        // RGB_565 (metade da memória, como no FotosProtetor): foto de 24 MP fica 3000x2000 = 12 MB, não 24 MB, na TV de 32 bits.
        return Images.decodeSized("player/NetworkMediaFetch", bytes, SampleSize.Mode.ANY_SIDE_HALF, 1920, 1080, config = Bitmap.Config.RGB_565)
    }
}
