package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Http
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.resources.R

/**
 * A parte Android dos addons (16/11/2026; regras e protocolo em [AddonsProtocolo]): onde a lista mora, como se fala com
 * um addon pela rede e as perguntas que as telas fazem (catálogo, ficha, fontes). Tudo aqui bloqueia: chamar fora da
 * thread da tela.
 *
 * A lista fica no prefs "addons" (vai no backup completo: é configuração). O painel grava no processo da HOME e a tela
 * Addons lê no ":player" pelo dono (CrossProcessPrefs.kt). O aceite dos termos ("quem instala responde pelo conteúdo") fica
 * no mesmo prefs e também viaja no backup: foi o dono quem aceitou.
 */
object AddonsTv {
    const val PREFS = "addons"
    private const val LISTA = "lista"
    private const val ACEITE = "aceite_termos"
    private const val TEMPO_MS = 12_000
    private const val MAX_BYTES = 3_000_000

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun instalados(ctx: Context): List<AddonsProtocolo.Instalado> = AddonsProtocolo.deJson(prefs(ctx).getString(LISTA, null))

    private fun gravar(ctx: Context, l: List<AddonsProtocolo.Instalado>) =
        prefs(ctx).edit().putString(LISTA, AddonsProtocolo.paraJson(l)).apply()

    fun aceitou(ctx: Context): Boolean = prefs(ctx).getBoolean(ACEITE, false)
    fun aceitar(ctx: Context) = prefs(ctx).edit().putBoolean(ACEITE, true).apply()

    /** Uma troca da lista por vez (a tela da TV e o painel instalam e tiram): sem a trava, uma apagava a outra. */
    @Synchronized
    fun remover(ctx: Context, base: String) = gravar(ctx, instalados(ctx).filter { it.base != base })

    sealed class Resultado {
        data class Ok(val i: AddonsProtocolo.Instalado) : Resultado()
        data class Recusado(val motivo: AddonsProtocolo.Motivo) : Resultado()
        object Cheio : Resultado()
        object SemRede : Resultado()
        object SemAceite : Resultado()
    }

    /** Põe [novo] na lista de agora (a rede já foi, fora da trava). false = lista cheia. */
    @Synchronized
    fun guardar(ctx: Context, novo: AddonsProtocolo.Instalado): Boolean {
        gravar(ctx, AddonsProtocolo.instalar(instalados(ctx), novo) ?: return false)
        return true
    }

    /** Lê o manifesto do endereço colado e instala (ou atualiza). Precisa do aceite dos termos antes. */
    fun instalar(ctx: Context, colado: String): Resultado {
        if (!aceitou(ctx)) return Resultado.SemAceite
        val base = AddonsProtocolo.base(colado) ?: return Resultado.Recusado(AddonsProtocolo.Motivo.ENDERECO)
        val texto = baixar(AddonsProtocolo.urlManifesto(base)) ?: return Resultado.SemRede
        return when (val l = AddonsProtocolo.lerManifesto(texto)) {
            is AddonsProtocolo.Leitura.Recusado -> Resultado.Recusado(l.motivo)
            is AddonsProtocolo.Leitura.Ok -> {
                val novo = AddonsProtocolo.Instalado(base, l.m)
                if (guardar(ctx, novo)) Resultado.Ok(novo) else Resultado.Cheio
            }
        }
    }

    /**
     * GET de um addon. http e https (há addon caseiro na rede de casa sem certificado); segue até 3 redirecionamentos,
     * mas nunca de https para http. Sem cookie, sem senha. Null = falhou.
     */
    fun baixar(url: String): String? {
        fun aceita(u: String) = u.startsWith("https://") || u.startsWith("http://")
        if (!aceita(url)) return null
        var atual = url
        return try {
            Http.call(Http.Request(url, headers = mapOf("Accept" to "application/json"), connectMs = TEMPO_MS, readMs = TEMPO_MS,
                redirects = Http.Redirects.Checked(3) { prox ->
                    // Nunca de https para http (conferido contra o salto anterior, como antes).
                    val ok = aceita(prox) && !(atual.startsWith("https://") && !prox.startsWith("https://"))
                    if (ok) atual = prox
                    ok
                })) { r ->
                // 3xx sem destino (e o 304, que o Checked devolve) caem aqui: null, como antes.
                if (r.code !in 200..299) return@call null
                r.stream()?.use { e ->
                    val saida = java.io.ByteArrayOutputStream(); val buf = ByteArray(16_384)
                    while (saida.size() < MAX_BYTES) { val n = e.read(buf); if (n < 0) break; saida.write(buf, 0, n) }
                    saida.toString("UTF-8")
                }
            }
        } catch (_: Exception) { null }
    }

    // ---------------------------------------------------------------- lista curada (18/11/2026, RecommendedAddons)

    private const val REC_JSON = "recomendados_json"
    private const val REC_QUANDO = "recomendados_quando"

    /** Um add-on da lista curada, pronto para a tela: nome e texto já no idioma da TV. */
    data class Sugerido(val e: RecommendedAddons.Entry, val nome: String, val texto: String)

    /** Nome traduzido de uma seção ([RecommendedAddons.GROUPS]). */
    fun nomeGrupo(ctx: Context, g: String): String = ctx.getString(when (g) {
        "movies_series" -> R.string.ad_grupo_filmes_series
        "anime" -> R.string.ad_grupo_anime
        "tv" -> R.string.ad_grupo_tv
        "subtitles" -> R.string.ad_grupo_legendas
        "music" -> R.string.ad_grupo_musica
        else -> R.string.ad_grupo_outros
    })

    /** Seção de um addon instalado, pelo manifesto (tipos + recursos). */
    fun grupoDe(a: AddonsProtocolo.Instalado): String =
        RecommendedAddons.groupOf(a.m.tipos, a.m.recursos.map { it.nome }.distinct())

    /** A lista atual (do servidor, se já veio; senão a embutida), sem o que já está instalado. Não acessa a rede. */
    fun sugeridos(ctx: Context): List<Sugerido> {
        val lista = RecommendedAddons.parse(prefs(ctx).getString(REC_JSON, null)) ?: RecommendedAddons.BUILT_IN
        val inst = instalados(ctx)
        return RecommendedAddons.toShow(lista, inst.map { it.m.id }.toSet(), inst.map { it.base }.toSet(), BuildConfig.PLAY).map { e ->
            // Referência direta ao R (não getIdentifier): o encolhedor de recursos do Release apagaria o texto.
            val res = when (RecommendedAddons.textKey(e.id)) {
                "streaming" -> R.string.ad_sug_streaming
                "tmdb" -> R.string.ad_sug_tmdb
                "mubi" -> R.string.ad_sug_mubi
                "kitsu" -> R.string.ad_sug_kitsu
                "animeseason" -> R.string.ad_sug_animeseason
                "opensubtitles" -> R.string.ad_sug_opensubtitles
                "livechannels" -> R.string.ad_sug_livechannels
                "publicdomain" -> R.string.ad_sug_publicdomain
                else -> 0
            }
            Sugerido(e, RecommendedAddons.name(e.id) ?: e.id, if (res != 0) ctx.getString(res) else "")
        }
    }

    /** Pergunta ao servidor no máximo 1 vez por dia (fora da thread da tela). Falhou: fica a lista que já havia. */
    fun atualizarSugeridos(ctx: Context) {
        val p = prefs(ctx)
        if (ClockAge.of(p.getLong(REC_QUANDO, 0)) < RecommendedAddons.REFRESH_MS) return
        p.edit().putLong(REC_QUANDO, System.currentTimeMillis()).apply()
        val texto = baixar(RecommendedAddons.URL) ?: return
        if (RecommendedAddons.parse(texto) != null) p.edit().putString(REC_JSON, texto).apply()
    }

    // ---------------------------------------------------------------- perguntas das telas

    data class Linha(val addon: AddonsProtocolo.Instalado, val cat: AddonsProtocolo.CatalogoDecl)

    /** As linhas de catálogo de todos os addons (só as que não exigem extra que não sabemos dar). */
    fun linhas(ctx: Context): List<Linha> = instalados(ctx).flatMap { a ->
        if (!a.m.tem("catalog")) emptyList() else a.m.catalogos.filter { it.listavel }.map { Linha(a, it) }
    }

    fun catalogo(l: Linha, skip: Int = 0, genero: String? = null, busca: String? = null): List<AddonsProtocolo.Item> {
        val ex = buildList {
            if (busca != null) add("search" to busca)
            (genero ?: l.cat.generoPadrao())?.let { add("genre" to it) }
            if (skip > 0) add("skip" to skip.toString())
        }
        return baixar(AddonsProtocolo.url(l.addon.base, "catalog", l.cat.tipo, l.cat.id, ex))
            ?.let { AddonsProtocolo.lerCatalogo(it, l.cat.tipo) }.orEmpty()
    }

    /** Busca em todos os catálogos que aceitam busca. */
    fun buscar(ctx: Context, termo: String): List<Pair<Linha, List<AddonsProtocolo.Item>>> =
        instalados(ctx).flatMap { a -> a.m.catalogos.filter { it.temBusca }.map { Linha(a, it) } }
            .map { l -> l to catalogo(l, busca = termo) }.filter { it.second.isNotEmpty() }

    /**
     * A ficha: primeiro o addon que mostrou o item (se ele tem `meta` para esse id), depois os outros com `meta`, e para
     * ids `tt…` o TMDB. Null = ninguém sabe nada além do que o catálogo já deu.
     */
    fun ficha(ctx: Context, item: AddonsProtocolo.Item, origem: AddonsProtocolo.Instalado?): AddonsProtocolo.Ficha? {
        val candidatos = (listOfNotNull(origem) + instalados(ctx).filter { it.base != origem?.base })
            .filter { it.m.atende("meta", item.tipo, item.id) }
        for (a in candidatos) {
            val f = baixar(AddonsProtocolo.url(a.base, "meta", item.tipo, item.id))?.let { AddonsProtocolo.lerFicha(it, item.tipo) }
            if (f != null && (item.tipo != "series" || f.videos.isNotEmpty())) return f
        }
        return if (InfoExterna.idImdbValido(item.id)) fichaTmdb(item) else null
    }

    private fun fichaTmdb(item: AddonsProtocolo.Item): AddonsProtocolo.Ficha? {
        if (!InfoExternaCache.temTmdb()) return null   // TMDB só no Pro com contrato (DataSources, 19/11/2026)
        val k = ServicosContas.chavesApp().tmdb.takeIf { it.isNotBlank() } ?: return null
        val idioma = InfoExterna.idiomaTmdb()
        val cab = InfoExterna.tmdbCabecalhos(k, ServicosFilmes.agente(BuildConfig.VERSION_CODE))
        fun pedir(u: String) = runCatching { ServicosContas.pedir(u, cab) }.getOrNull()?.takeIf { it.codigo == 200 }?.corpo
        val achado = AddonsTmdb.urlFind(k, item.id, idioma)?.let(::pedir)?.let { AddonsTmdb.lerFind(it, item.id, item.tipo) } ?: return null
        val base = achado.item.copy(
            poster = item.poster.ifEmpty { achado.item.poster }, fundo = item.fundo.ifEmpty { achado.item.fundo },
            sinopse = achado.item.sinopse.ifEmpty { item.sinopse })
        if (!achado.serie) return AddonsProtocolo.Ficha(base, emptyList(), "")
        val temporadas = pedir(AddonsTmdb.urlSerie(k, achado.tmdb, idioma))?.let(AddonsTmdb::lerTemporadas).orEmpty()
        val videos = temporadas.take(40).flatMap { t ->
            pedir(AddonsTmdb.urlTemporada(k, achado.tmdb, t, idioma))?.let { AddonsTmdb.lerEpisodios(it, item.id, t) }.orEmpty()
        }
        return AddonsProtocolo.Ficha(base, videos, "")
    }

    /**
     * Proposta 3 (03/12/2026): a legenda que um add-on de legendas (o OpenSubtitles do Stremio, por exemplo) tem para este
     * vídeo no idioma da TV. Pergunta a cada add-on que atende `subtitles`, na ordem da lista, e baixa a primeira que for
     * SRT de verdade (WebVTT fica de fora: o player carrega a legenda baixada como SRT). Devolve o nome do add-on e o
     * texto. Não gasta o limite do OpenSubtitles nem precisa de conta. Bloqueia (rede).
     */
    fun legendaPara(ctx: Context, tipo: String, videoId: String, idioma: String): Pair<String, String>? {
        for (a in instalados(ctx).filter { it.m.atende("subtitles", tipo, videoId) }) {
            val lista = baixar(AddonsProtocolo.url(a.base, "subtitles", tipo, videoId))?.let(AddonsProtocolo::lerLegendas) ?: continue
            for (l in AddonsProtocolo.legendasNoIdioma(lista, idioma).take(3)) {
                val texto = baixarLegenda(l.url) ?: continue
                if (texto.trimStart().startsWith("WEBVTT") || !LegendaExterna.pareceSrt(texto)) continue
                return a.m.nome to texto
            }
        }
        return null
    }

    private fun baixarLegenda(url: String): String? {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        return runCatching {
            Http.call(Http.Request(url, connectMs = TEMPO_MS, readMs = TEMPO_MS, userAgent = LegendaExterna.AGENTE)) { r ->
                if (r.code !in 200..299) null else r.bytes(LegendaExterna.MAX_SRT + 1, cut = true)?.let(LegendaExterna::decodificar)
            }
        }.getOrNull()
    }

    /** Fontes HTTP de todos os addons que atendem esse vídeo, com o nome do addon. */
    fun fontes(ctx: Context, tipo: String, videoId: String): List<Pair<AddonsProtocolo.Instalado, AddonsProtocolo.Fonte>> =
        // Play (PlayPolicy.Power.ADDON_STREAMS): só na versão completa e só depois do aceite dos termos dos add-ons; na reserva, nada.
        if (!PlayPolicy.allowed(PlayPolicy.Power.ADDON_STREAMS, BuildConfig.PLAY) || (BuildConfig.PLAY && !aceitou(ctx))) emptyList()
        else instalados(ctx).filter { it.m.atende("stream", tipo, videoId) }.flatMap { a ->
            baixar(AddonsProtocolo.url(a.base, "stream", tipo, videoId))?.let { AddonsProtocolo.lerFontes(it) }.orEmpty().map { a to it }
        }
}
