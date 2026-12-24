package br.paulo.tvlauncher.player

import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.DiskWriteQueue
import br.paulo.tvlauncher.JsonEmFluxo
import java.io.File

/*
 * Filmes e séries do player (contas Xtream e listas M3U): catálogos com cache em disco e na memória, fichas e endereços
 * para tocar. Saiu do PlayerCarga.kt (refatoração G, fase 5) sem mudar nada: são extensões de [PlayerCarga], então quem
 * chama continua escrevendo `PlayerCarga.filmes(ctx)` (fora do pacote player, com o import da função).
 */

// ---------------------------------------------------------------- filmes (só contas Xtream)

internal fun PlayerCarga.arquivoFilmes(ctx: Context, id: String) = File(PlayerArmazem.pastaCatalogo(ctx), "$id.filmes.json")
internal fun PlayerCarga.arquivoSeries(ctx: Context, id: String) = File(PlayerArmazem.pastaCatalogo(ctx), "$id.series.json")

/**
 * O catálogo de filmes ou séries no disco precisa ser baixado de novo (algum arquivo falta ou passou da validade)?
 * Barato (só a data dos arquivos). As telas de Filmes e Séries abrem pelo cache e, se for o caso, atualizam em segundo
 * plano (12/11/2026: com o cache vencido a tela esperava o download inteiro, ~10 s na Sala).
 * Na lista M3U, filmes e séries saem do cache dos canais: sem olhar para ele, quem só abre Filmes e Séries ficava com a
 * lista do primeiro dia para sempre (24/12/2026).
 */
fun PlayerCarga.catalogoVelho(ctx: Context, series: Boolean): Boolean {
    val agora = System.currentTimeMillis()
    return PlayerArmazem.fontes(ctx).any { f ->
        val a = when {
            f.xtream == null -> arquivoCanais(ctx, f)
            series -> arquivoSeries(ctx, f.id)
            else -> arquivoFilmes(ctx, f.id)
        }
        !a.exists() || ClockAge.of(a.lastModified(), agora) >= VALIDADE_LISTA
    }
}

/** Há alguma conta Xtream? (só essas têm filmes e séries pelo protocolo.) */
fun PlayerCarga.temVod(ctx: Context): Boolean = PlayerArmazem.fontes(ctx).any { it.xtream != null || vodM3u(ctx, it.id) > 0 }

// ---------------------------------------------------------------- filmes e séries de lista M3U (ideia 26)

private const val PREFS_VOD_M3U = "player_vod_m3u"
/** Quantos filmes e episódios a lista M3U [fonteId] trazia da última vez que foi lida (barato: a HOME pergunta). */
fun PlayerCarga.vodM3u(ctx: Context, fonteId: String): Int =
    ctx.getSharedPreferences(PREFS_VOD_M3U, Context.MODE_PRIVATE).getInt(fonteId, 0)

private fun PlayerCarga.catalogoM3u(ctx: Context, fonte: FonteTv, soCache: Boolean, forcar: Boolean = false): M3uVod.Catalogo {
    val canais = if (soCache) {
        val cache = arquivoCanais(ctx, fonte)
        if (cache.exists()) runCatching { PlayerDados.canaisDeJson(cache.readText(), fonte) }.getOrDefault(emptyList()) else emptyList()
    } else canaisDaFonte(ctx, fonte, forcar)
    return M3uVod.montar(canais, fonte.id).also { cat ->
        if (canais.isNotEmpty()) ctx.getSharedPreferences(PREFS_VOD_M3U, Context.MODE_PRIVATE).edit()
            .putInt(fonte.id, cat.filmes.size + cat.episodios.values.sumOf { t -> t.values.sumOf { it.size } }).apply()
    }
}

/**
 * Endereço (e User-Agent, se a lista pedir) de um filme ou episódio de lista M3U, pelo id estável da entrada.
 * Vem do cache da lista (que já guarda os endereços dos canais M3U). Fora da thread da tela.
 */
fun PlayerCarga.urlM3u(ctx: Context, fonteId: String, id: String): Pair<String, String>? {
    val fonte = PlayerArmazem.fontes(ctx).firstOrNull { it.id == fonteId && it.xtream == null } ?: return null
    return canaisDaFonte(ctx, fonte).firstOrNull { it.id == id }?.let { it.url to it.agenteUsuario }
}

/**
 * Catálogo guardado no disco, lido uma vez por processo (21/11/2026, regra da inteligência global: Filmes ficava
 * ~2,5 s em "Carregando" a cada abertura, relendo 21 mil filmes do JSON). A cópia na memória vale enquanto o arquivo
 * não muda (data + tamanho) e é uma SoftReference: se a TV precisar de memória, o Android a solta e a próxima
 * abertura lê o disco de novo, como antes.
 */
private class CatalogoGuardado(val data: Long, val tamanho: Long, val lista: java.lang.ref.SoftReference<List<Any>>)
private val guardados = java.util.concurrent.ConcurrentHashMap<String, CatalogoGuardado>()

@Suppress("UNCHECKED_CAST")
internal fun <T : Any> PlayerCarga.lerGuardado(arq: File, ler: (File) -> List<T>): List<T> {
    if (!arq.exists()) return emptyList()
    val data = arq.lastModified(); val tamanho = arq.length()
    guardados[arq.path]?.takeIf { it.data == data && it.tamanho == tamanho }?.lista?.get()?.let { return it as List<T> }
    val t0 = android.os.SystemClock.elapsedRealtime()
    val lista = ler(arq)
    Log.i(TAG, "catálogo ${arq.name}: ${lista.size} itens lidos do disco em ${android.os.SystemClock.elapsedRealtime() - t0} ms")
    if (lista.isNotEmpty()) guardados[arq.path] = CatalogoGuardado(data, tamanho, java.lang.ref.SoftReference(lista))
    return lista
}

/**
 * O catálogo do disco pela cópia binária (CatalogBin, 15/12/2026: ~10× mais rápida que o JSON); sem cópia válida,
 * lê o JSON como antes e deixa a cópia pronta para a próxima abertura, em segundo plano (gravar já na leitura
 * tiraria tempo da tela que está esperando). A marca do JSON é pega ANTES de lê-lo: se ele mudar no meio, a
 * cópia sai com a marca velha e é ignorada.
 */
private fun PlayerCarga.filmesDoDisco(json: File, fonteId: String): List<Filme> {
    CatalogBin.lerFilmes(json, fonteId)?.let { Log.i(TAG, "catálogo ${json.name}: cópia binária"); return it }
    val marca = CatalogBin.marca(json)
    return Vod.filmesDeArquivo(json, fonteId).also { l ->
        if (l.isNotEmpty()) br.paulo.tvlauncher.Fundo.rodar("catalogo-bin") { CatalogBin.gravarFilmes(json, marca, l) }
    }
}

private fun PlayerCarga.seriesDoDisco(json: File, fonteId: String): List<Serie> {
    CatalogBin.lerSeries(json, fonteId)?.let { Log.i(TAG, "catálogo ${json.name}: cópia binária"); return it }
    val marca = CatalogBin.marca(json)
    return Series.seriesDeArquivo(json, fonteId).also { l ->
        if (l.isNotEmpty()) br.paulo.tvlauncher.Fundo.rodar("catalogo-bin") { CatalogBin.gravarSeries(json, marca, l) }
    }
}

/**
 * Cópia binária logo depois de baixar a lista (15/12/2026): sem isso, a 1ª abertura de Filmes depois de cada download
 * (a cada 12 h) ainda pagava ~3,3 s lendo o JSON na Sala. Roda em segundo plano e relê o JSON recém-gravado, em vez de
 * gravar a lista baixada: assim a cópia é exatamente o que a leitura do JSON daria (mesma regra da cópia feita na
 * abertura). A marca é pega antes de ler; se o JSON mudar no meio, a cópia sai com marca velha e é ignorada.
 */
private fun PlayerCarga.copiaAposBaixar(json: File, gravar: (marca: Pair<Long, Long>) -> Boolean) {
    br.paulo.tvlauncher.Fundo.rodar("catalogo-bin") {
        val marca = CatalogBin.marca(json)
        val t0 = android.os.SystemClock.elapsedRealtime()
        val ok = runCatching { gravar(marca) }.getOrDefault(false)
        Log.i(TAG, "catálogo ${json.name}: cópia binária após baixar ${if (ok) "pronta" else "não gravada"} em ${android.os.SystemClock.elapsedRealtime() - t0} ms")
    }
}

/**
 * O catálogo para abrir a tela de Filmes ou Séries (refatoração G, 04/12/2026; a regra estava copiada nas duas telas):
 * pelo cache na hora; se ele venceu, baixa em segundo plano para a próxima vez (sem trocar a grade na mão de quem já
 * está navegando). Sem cache nenhum, espera o download. A outra tela do catálogo vai para a memória junto: trocar de
 * uma para a outra abre sem espera. Fora da thread da tela.
 */
fun PlayerCarga.filmesParaTela(ctx: Context, depois: () -> Unit = {}): List<Filme> = paraTela(ctx, series = false, depois) { filmes(ctx, soCache = it) }

fun PlayerCarga.seriesParaTela(ctx: Context, depois: () -> Unit = {}): List<Serie> = paraTela(ctx, series = true, depois) { series(ctx, soCache = it) }

/** [depois] roda quando a atualização em segundo plano termina (a tela confere de novo se o servidor respondeu). */
private fun <T> PlayerCarga.paraTela(ctx: Context, series: Boolean, depois: () -> Unit, ler: (soCache: Boolean) -> List<T>): List<T> {
    val cache = ler(true)
    val lista = cache.ifEmpty { ler(false) }
    if (cache.isNotEmpty() && catalogoVelho(ctx, series))
        br.paulo.tvlauncher.Fundo.rodar(if (series) "series-atualizar" else "filmes-atualizar") { runCatching { ler(false) }; runCatching(depois) }
    br.paulo.tvlauncher.Fundo.rodar("catalogo-aquecer") { aquecer(ctx.applicationContext) }
    return lista
}

/** Lê os catálogos de filmes e séries para a memória (fora da tela), para a outra tela abrir sem espera. */
fun PlayerCarga.aquecer(ctx: Context) {
    runCatching { filmes(ctx, soCache = true) }
    runCatching { series(ctx, soCache = true) }
}

/** Filmes de todas as contas Xtream. Cache de 12 h por conta; sem rede, o cache velho. */
fun PlayerCarga.filmes(ctx: Context, forcar: Boolean = false, soCache: Boolean = false): List<Filme> =
    filmesDasContas(ctx, forcar, soCache).also { l -> if (l.isNotEmpty()) br.paulo.tvlauncher.Fundo.rodar("historico-filmes") { HistoricoEstavel.reconciliarFilmes(ctx.applicationContext, l) } }

private fun PlayerCarga.filmesDasContas(ctx: Context, forcar: Boolean, soCache: Boolean): List<Filme> = PlayerArmazem.fontes(ctx).flatMap { fonte ->
    val conta = fonte.xtream ?: return@flatMap catalogoM3u(ctx, fonte, soCache, forcar).filmes
    val cache = arquivoFilmes(ctx, fonte.id)
    // soCache: quem chama não pode baixar (ex.: a HOME montando a lista de categorias infantis)
    if (soCache) return@flatMap lerGuardado(cache) { filmesDoDisco(it, fonte.id) }
    val fresco = cache.exists() && ClockAge.of(cache.lastModified()) < VALIDADE_LISTA
    if (fresco && !forcar) lerGuardado(cache) { filmesDoDisco(it, fonte.id) }.takeIf { it.isNotEmpty() }?.let { return@flatMap it }
    val baixados = runCatching {
        val cats = categoriasOuFalha(Vod.urlCategoriasFilmes(conta))   // falhou: fica a guardada
        abrir(Vod.urlFilmes(conta), MAX_FLUXO).use { Vod.lerFilmes(JsonEmFluxo.objetos(it.reader()), fonte.id, cats) }
    }.onFailure { Log.w(TAG, "filmes de ${fonte.servidorVisivel}: ${it.javaClass.simpleName}"); ServidorSaude.falhou(ctx, fonte.id, it) }.getOrNull()
    if (!baixados.isNullOrEmpty()) {
        ServidorSaude.deuCerto(ctx, fonte.id)
        gravarAtomicoEscrevendo(cache) { Vod.escreverFilmes(baixados, it) }
        copiaAposBaixar(cache) { m -> Vod.filmesDeArquivo(cache, fonte.id).let { it.isNotEmpty() && CatalogBin.gravarFilmes(cache, m, it) } }
        baixados
    } else if (cache.exists()) filmesDoDisco(cache, fonte.id) else emptyList()
}

/**
 * A ficha (sinopse, elenco...) de um filme. Vem da rede; sem rede, a última que deu certo (ideia 22, 14/11/2026:
 * antes, sem rede, sem ficha).
 */
fun PlayerCarga.fichaFilme(ctx: Context, f: Filme): FichaFilme? = fichaFilmeDaRede(ctx, f) ?: fichaFilmeGuardada(ctx, f)

/** Só a resposta de agora do servidor (que fica guardada); null = ele não respondeu. Quem já mostra a guardada usa esta. */
fun PlayerCarga.fichaFilmeDaRede(ctx: Context, f: Filme): FichaFilme? {
    val conta = contaEfetiva(ctx, f.fonteId)?.xtream ?: return null
    return fichaDaRede(ctx, FimDoVideo.nomeFicha(f.fonteId, false, f.id), { Vod.lerFicha(it) }) {
        baixarTexto(Vod.urlFichaFilme(conta, f.id), 2L * 1024 * 1024)
    }
}

/**
 * A ficha já guardada no disco, sem ir à rede (a ficha rápida do pôster em foco, 14/11/2026: pedir ao servidor a
 * cada passo do controle seria uma enxurrada). null = nunca foi aberta.
 */
fun PlayerCarga.fichaFilmeGuardada(ctx: Context, f: Filme): FichaFilme? = lerGuardada(ctx, FimDoVideo.nomeFicha(f.fonteId, false, f.id)) { Vod.lerFicha(it) }
fun PlayerCarga.fichaSerieGuardada(ctx: Context, s: Serie): FichaSerie? = lerGuardada(ctx, FimDoVideo.nomeFicha(s.fonteId, true, s.id)) { Series.lerFicha(it) }

/** Fichas de filme/série: cache, vai para o pen drive quando há um (ExternalStore). */
private fun PlayerCarga.pastaFichas(ctx: Context) = br.paulo.tvlauncher.ExternalStore.cache(ctx, "fichas", File(ctx.cacheDir, "fichas"))

private fun <T> PlayerCarga.lerGuardada(ctx: Context, nome: String, ler: (String) -> T?): T? {
    return textoGuardado(File(pastaFichas(ctx), nome))?.let { t -> runCatching { ler(t) }.getOrNull() }
}

/**
 * A ficha que o servidor manda agora; a resposta boa fica em cacheDir/fichas. Se a rede falhar, null.
 * cacheDir: o Android pode limpar quando falta espaço, e o backup não leva. No máximo FimDoVideo.FICHAS_MAX arquivos.
 */
private fun <T> PlayerCarga.fichaDaRede(ctx: Context, nome: String, ler: (String) -> T?, baixar: () -> String): T? {
    val pasta = pastaFichas(ctx)
    val arq = File(pasta, nome)
    val daRede = runCatching { baixar() }.onFailure { Log.w(TAG, "ficha: ${it.javaClass.simpleName}") }.getOrNull()
    val lida = daRede?.let { t -> runCatching { ler(t) }.getOrNull() }
    if (lida != null && daRede != null) {
        // A tela não espera o pen drive (DiskWriteQueue): a ficha abre e a cópia é gravada quando a tela ficar quieta.
        gravarFichas.put(arq, daRede.toByteArray(Charsets.UTF_8)) { alvo, bytes ->
            pasta.mkdirs()
            gravarAtomico(alvo, bytes.toString(Charsets.UTF_8))
            val todos = pasta.listFiles().orEmpty().associate { it.name to it.lastModified() }
            FimDoVideo.podar(todos).forEach { File(pasta, it).delete() }
        }
        return lida
    }
    return null
}

/** Fichas que esperam a gravação. Teto pequeno: são textos, e a ficha perdida é baixada de novo. */
private val gravarFichas = DiskWriteQueue(2L * 1024 * 1024)

/** O texto guardado de uma ficha: o que ainda espera a gravação ou o do disco. */
private fun textoGuardado(arq: File): String? = gravarFichas.pending(arq)?.toString(Charsets.UTF_8)
    ?: DiskWriteQueue.reading { runCatching { if (arq.exists()) arq.readText() else null }.getOrNull() }

// ---------------------------------------------------------------- séries (só contas Xtream)

/** Séries de todas as contas Xtream. Cache de 12 h por conta; sem rede, o cache velho. */
fun PlayerCarga.series(ctx: Context, forcar: Boolean = false, soCache: Boolean = false): List<Serie> =
    seriesDasContas(ctx, forcar, soCache).also { l -> if (l.isNotEmpty()) br.paulo.tvlauncher.Fundo.rodar("historico-series") { HistoricoEstavel.reconciliarSeries(ctx.applicationContext, l) } }

private fun PlayerCarga.seriesDasContas(ctx: Context, forcar: Boolean, soCache: Boolean): List<Serie> = PlayerArmazem.fontes(ctx).flatMap { fonte ->
    val conta = fonte.xtream ?: return@flatMap catalogoM3u(ctx, fonte, soCache, forcar).series
    val cache = arquivoSeries(ctx, fonte.id)
    if (soCache) return@flatMap lerGuardado(cache) { seriesDoDisco(it, fonte.id) }
    val fresco = cache.exists() && ClockAge.of(cache.lastModified()) < VALIDADE_LISTA
    if (fresco && !forcar) lerGuardado(cache) { seriesDoDisco(it, fonte.id) }.takeIf { it.isNotEmpty() }?.let { return@flatMap it }
    val baixadas = runCatching {
        val cats = categoriasOuFalha(Series.urlCategorias(conta))   // falhou: fica a guardada
        abrir(Series.urlSeries(conta), MAX_FLUXO).use { Series.lerSeries(JsonEmFluxo.objetos(it.reader()), fonte.id, cats) }
    }.onFailure { Log.w(TAG, "séries de ${fonte.servidorVisivel}: ${it.javaClass.simpleName}"); ServidorSaude.falhou(ctx, fonte.id, it) }.getOrNull()
    if (!baixadas.isNullOrEmpty()) {
        ServidorSaude.deuCerto(ctx, fonte.id)
        gravarAtomicoEscrevendo(cache) { Series.escreverSeries(baixadas, it) }
        copiaAposBaixar(cache) { m -> Series.seriesDeArquivo(cache, fonte.id).let { it.isNotEmpty() && CatalogBin.gravarSeries(cache, m, it) } }
        baixadas
    } else if (cache.exists()) seriesDoDisco(cache, fonte.id) else emptyList()
}

/** Ficha e episódios de uma série. Rede primeiro (episódio novo aparece na hora); sem rede, a do disco (ideia 22). */
fun PlayerCarga.fichaSerie(ctx: Context, s: Serie): FichaSerie? = fichaSerieDaRede(ctx, s) ?: fichaSerieGuardada(ctx, s)

/** Só a resposta de agora do servidor (que fica guardada); null = ele não respondeu. Quem já mostra a guardada usa esta. */
fun PlayerCarga.fichaSerieDaRede(ctx: Context, s: Serie): FichaSerie? {
    val fonte = PlayerArmazem.fontes(ctx).firstOrNull { it.id == s.fonteId } ?: return null
    // Lista M3U (ideia 26): os episódios saem da própria lista; não há sinopse nem elenco.
    val conta = (contaEfetiva(ctx, s.fonteId) ?: fonte).xtream ?: return catalogoM3u(ctx, fonte, soCache = false).episodios[s.id]?.let { FichaSerie(temporadas = it) }
    return fichaDaRede(ctx, FimDoVideo.nomeFicha(s.fonteId, true, s.id), { Series.lerFicha(it) }) {
        baixarTexto(Series.urlFicha(conta, s.id), 10L * 1024 * 1024)
    }
}

/** A conta que serve a conta [fonteId] agora: outra com o mesmo usuário se o servidor dela está fora (PlayerDados.contaEfetiva). */
fun PlayerCarga.contaEfetiva(ctx: Context, fonteId: String): FonteTv? {
    val todas = PlayerArmazem.fontes(ctx)
    val f = todas.firstOrNull { it.id == fonteId } ?: return null
    return PlayerDados.contaEfetiva(f, todas, ServidorSaude.avisos(ctx).mapTo(HashSet()) { it.fonteId })
}

/** O endereço para tocar (com a senha: não guardar, não logar). */
fun PlayerCarga.urlFilme(ctx: Context, f: Filme): String? =
    contaEfetiva(ctx, f.fonteId)?.xtream?.let { Vod.urlFilme(it, f) } ?: urlM3u(ctx, f.fonteId, f.id)?.first
