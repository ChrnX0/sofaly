package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.logFailure
import android.content.Context
import android.util.Log
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.player.InfoExterna.Guardado

/**
 * Manutenção da noite das notas de fora (Trakt e Simkl), com o disco de [InfoExternaCache]. Saiu de InfoExternaCache.kt
 * na fase 5 da refatoração G (09/12/2026); a ManutencaoNoturna continua chamando [InfoExternaCache.noturnoTrakt] e
 * [InfoExternaCache.noturnoSimkl].
 */
internal object InfoExternaNightly {
    private const val TAG = "TvLauncher.InfoExterna"

    /**
     * Nota do Trakt para todos, sem login (16/11/2026, no lugar do arquivo do IMDb, que é só para uso não comercial).
     * De madrugada, para os títulos da lista com id do TMDB (da lista ou já achado) e nota vencida, uma pergunta por
     * título ao Trakt, no máximo [MAX_TRAKT_POR_NOITE], primeiro os que a pessoa marcou e depois os mais novos. Ritmo de
     * ~1,4 por segundo: o limite do Trakt é 500 GET a cada 5 min por chave e IP (developer.trakt.tv/docs/rate-limiting).
     * Devolve quantos ganharam nota, ou -1 sem chave/lista. Bloqueia (rede).
     */
    fun trakt(ctx: Context): Int {
        val app = ctx.applicationContext
        val id = InfoExternaCache.chaves().traktId.takeIf { it.isNotBlank() } ?: return -1
        val agora = System.currentTimeMillis()
        val fila = filaDaNoite(app, MAX_TRAKT_POR_NOITE) { agora - (it?.traktEm ?: 0) in 0 until InfoExterna.TRAKT_VALIDADE_MS } ?: return -1
        val cab = ServicosFilmes.traktCabecalhos(id, BuildConfig.VERSION_CODE)
        var n = 0
        for ((ch, tmdb, serie) in fila) {
            val r = runCatching { ServicosContas.pedir(InfoExterna.urlTraktPorTmdb(tmdb, serie), cab) }.logFailure("TvLauncher.InfoExterna", "trakt").getOrNull() ?: break
            if (r.codigo == 429) { Log.i(TAG, "Trakt: limite"); break }
            if (r.codigo !in 200..299) { Log.w(TAG, "Trakt: ${r.codigo}"); break }
            val nota = InfoExterna.lerNotaTrakt(r.corpo, serie)
            if (nota != null) n++
            synchronized(InfoExternaCache.trava) {
                val m = InfoExternaCache.mapa(app); val g = m[ch] ?: Guardado()
                // Sem nota (não achou ou poucos votos): guarda a data, para não perguntar de novo por 30 dias.
                InfoExternaCache.por(m, ch, g.copy(tmdb = g.tmdb ?: tmdb, traktNota = nota, traktEm = agora))
            }
            Thread.sleep(700)
        }
        synchronized(InfoExternaCache.trava) { InfoExternaCache.gravar(app) }
        Log.i(TAG, "Trakt: $n notas de ${fila.size} títulos")
        return n
    }

    private const val MAX_TRAKT_POR_NOITE = 600

    /**
     * Os títulos da lista com id do TMDB (da lista ou já achado) que ainda não estão [emDia]: primeiro os que a pessoa
     * marcou, depois os mais novos; no máximo [max]. null sem lista. (chave, tmdb, série)
     */
    private fun filaDaNoite(app: Context, max: Int, emDia: (Guardado?) -> Boolean): List<Triple<String, Int, Boolean>>? {
        val filmes = runCatching { PlayerCarga.filmes(app, soCache = true) }.logFailure("TvLauncher.InfoExterna", "filmes").getOrDefault(emptyList())
        val series = runCatching { PlayerCarga.series(app, soCache = true) }.logFailure("TvLauncher.InfoExterna", "series").getOrDefault(emptyList())
        if (filmes.isEmpty() && series.isEmpty()) return null
        val marcados = PlayerArmazem.interesses(app, false) + PlayerArmazem.interesses(app, true) + PlayerArmazem.posicoes(app).keys
        return (filmes.map { Triple(it.chave, it.tmdb, false) to it.adicionado } + series.map { Triple(it.chave, it.tmdb, true) to it.atualizada })
            .sortedWith(compareBy({ it.first.first !in marcados }, { -it.second }))
            .map { it.first }
            .mapNotNull { (ch, t, s) ->
                val g = InfoExternaCache.guardado(app, ch); val tmdb = t?.takeIf { g == null || it !in g.recusados } ?: g?.tmdb ?: return@mapNotNull null
                if (emDia(g)) null else Triple(ch, tmdb, s)
            }
            .distinctBy { it.first }
            .take(max)
    }

    // ================================================================ Nota do Simkl (manutenção da noite)

    /**
     * Nota da comunidade do Simkl, SÓ para quem conectou a própria conta Simkl (17/11/2026), salvo com a licença e o
     * plano Pro ([DataSources.simklSemLogin], 19/11/2026). A Simkl respondeu que sincronizar a conta da pessoa não pede
     * licença comercial, mas mostrar a nota sem login pede; então o pedido vai com o token da pessoa e, sem conta (e sem a
     * licença), nada é pedido e as notas guardadas são apagadas ([forgetSimkl]). Como a do Trakt: de madrugada, até
     * [MAX_SIMKL_POR_NOITE] títulos, cada nota vale 30 dias. Uma pergunta por título (a ficha, em cache no Cloudflare). O
     * id do Simkl vem do que já sabemos (catálogo e biblioteca da pessoa); só título nunca visto passa pelo /redirect,
     * uma vez por id TMDB (pedido do Simkl, 18/11/2026). Para no primeiro erro ou
     * limite (429). Devolve quantos ganharam nota, ou -1 sem chave/lista. Bloqueia (rede).
     */
    fun simkl(ctx: Context): Int {
        val app = ctx.applicationContext
        val cliente = InfoExternaCache.chaves().simklId.takeIf { it.isNotBlank() } ?: return -1
        // Sem a conta Simkl da pessoa e sem a licença: nenhum pedido, e some a nota que tiver ficado (de antes de
        // 17/11/2026 ou de quem saiu). Com a licença (Pro), sem conta pede só com a chave do app.
        val token = ServicosContas.conta(app, ServicosFilmes.Servico.SIMKL)?.acesso?.takeIf { it.isNotBlank() }
        if (token == null && !MediaHost.simklSemLogin(app)) { forgetSimkl(app); return -1 }
        val agora = System.currentTimeMillis()
        val fila = filaDaNoite(app, MAX_SIMKL_POR_NOITE) { agora - (it?.simklEm ?: 0) in 0 until InfoExterna.SIMKL_VALIDADE_MS } ?: return -1
        val versao = BuildConfig.VERSION_CODE
        val cab = ServicosFilmes.simklCabecalhos(cliente, versao, token)
        // Ids já sabidos (catálogo + biblioteca da pessoa): o /redirect é busca ao vivo sem cache no Simkl e os ids não
        // mudam, então só pergunta por título nunca visto, e uma vez por id TMDB (não uma por versão). 18/11/2026.
        val conhecidos = InfoExterna.simklConhecidos(simklDoCatalogo(app), runCatching { MediaHost.simklLibraryIds(app) }.logFailure("TvLauncher.InfoExterna", "simklBiblioteca").getOrDefault(emptyMap()))
        val semSimkl = HashSet<String>()
        // Depois os arquivos prontos (sem limite, sem token): quem estiver neles já sai com id e nota, sem pergunta.
        val prontos = if (fila.isEmpty()) emptyMap() else arquivosSimkl(cliente, versao)
        var n = 0; var redirects = 0; var dosArquivos = 0
        for ((ch, tmdb, serie) in fila) {
            val k = InfoExterna.chaveTmdb(tmdb, serie)
            val doArquivo = prontos[serie to tmdb]
            var simkl = InfoExternaCache.guardado(app, ch)?.simkl ?: conhecidos[k] ?: doArquivo?.id
            if (doArquivo != null && doArquivo.id == simkl) {
                dosArquivos++
                if (doArquivo.nota != null) n++
                synchronized(InfoExternaCache.trava) {
                    val m = InfoExternaCache.mapa(app); val g = m[ch] ?: Guardado()
                    InfoExternaCache.por(m, ch, g.copy(tmdb = g.tmdb ?: tmdb, simkl = simkl, simklNota = doArquivo.nota, simklEm = agora))
                }
                continue
            }
            if (simkl == null && k !in semSimkl) {
                val r = runCatching { ServicosContas.pedir(InfoExterna.urlSimklRedirect(tmdb, serie, cliente, versao), cab) }.logFailure("TvLauncher.InfoExterna", "simklRedirect").getOrNull() ?: break
                redirects++
                if (r.codigo == 429) { Log.i(TAG, "Simkl: limite"); break }
                simkl = if (r.codigo in 300..399) InfoExterna.idSimklDoLocal(r.local, serie) else null
                if (simkl == null && r.codigo !in 300..499) { Log.w(TAG, "Simkl redirect: ${r.codigo}"); break }
                if (simkl != null) conhecidos[k] = simkl else semSimkl += k
                Thread.sleep(300)
            }
            var nota: Float? = null
            if (simkl != null) {
                // Ficha falhou: guarda ao menos o id que o /redirect achou (sem data: a nota é pedida de novo amanhã,
                // mas sem repetir o /redirect).
                fun guardarSoId() = synchronized(InfoExternaCache.trava) { val m = InfoExternaCache.mapa(app); val g = m[ch] ?: Guardado(); if (g.simkl == null) InfoExternaCache.por(m, ch, g.copy(simkl = simkl)) }
                val r = runCatching { ServicosContas.pedir(InfoExterna.urlSimklFicha(simkl, serie, cliente, versao), cab) }.logFailure("TvLauncher.InfoExterna", "simklFicha").getOrNull() ?: run { guardarSoId(); null } ?: break
                if (r.codigo == 429) { Log.i(TAG, "Simkl: limite"); guardarSoId(); break }
                if (r.codigo !in 200..299 && r.codigo != 404) { Log.w(TAG, "Simkl: ${r.codigo}"); guardarSoId(); break }
                nota = InfoExterna.lerNotaSimkl(r.corpo)
            }
            if (nota != null) n++
            synchronized(InfoExternaCache.trava) {
                val m = InfoExternaCache.mapa(app); val g = m[ch] ?: Guardado()
                // Sem nota (o Simkl não tem ou poucos votos): guarda a data, para não perguntar de novo por 30 dias.
                InfoExternaCache.por(m, ch, g.copy(tmdb = g.tmdb ?: tmdb, simkl = simkl, simklNota = nota, simklEm = agora))
            }
            Thread.sleep(500)
        }
        synchronized(InfoExternaCache.trava) { InfoExternaCache.gravar(app) }
        Log.i(TAG, "Simkl: $n notas de ${fila.size} títulos, $redirects /redirect, $dosArquivos dos arquivos prontos")
        return n
    }

    /** (tmdb, série, id do Simkl guardado) de cada título do catálogo com id TMDB. Sem rede. */
    private fun simklDoCatalogo(app: Context): List<Triple<Int, Boolean, Int?>> {
        val filmes = runCatching { PlayerCarga.filmes(app, soCache = true) }.logFailure("TvLauncher.InfoExterna", "filmes").getOrDefault(emptyList())
        val series = runCatching { PlayerCarga.series(app, soCache = true) }.logFailure("TvLauncher.InfoExterna", "series").getOrDefault(emptyList())
        return synchronized(InfoExternaCache.trava) {
            val m = InfoExternaCache.mapa(app)
            filmes.mapNotNull { f -> val g = m[f.chave]; val t = f.tmdb ?: g?.tmdb ?: return@mapNotNull null; Triple(t, false, g?.simkl) } +
                series.mapNotNull { x -> val g = m[x.chave]; val t = x.tmdb ?: g?.tmdb ?: return@mapNotNull null; Triple(t, true, g?.simkl) }
        }
    }

    /**
     * Baixa e junta os [InfoExterna.ARQUIVOS_SIMKL], um de cada vez (o texto de um sai da memória antes do próximo).
     * Arquivo que falhar fica de fora; os títulos dele caem no caminho de antes (/redirect + ficha). Bloqueia (rede).
     */
    private fun arquivosSimkl(cliente: String, versao: Int): Map<Pair<Boolean, Int>, InfoExterna.SimklDoArquivo> {
        val r = HashMap<Pair<Boolean, Int>, InfoExterna.SimklDoArquivo>()
        val cab = mapOf("User-Agent" to ServicosFilmes.agente(versao), "Accept" to "application/json")
        for ((caminho, serie) in InfoExterna.ARQUIVOS_SIMKL) {
            val resp = runCatching { ServicosContas.pedir(ServicosFilmes.simklUrlArquivo(caminho, cliente, versao), cab, maxBytes = MAX_ARQUIVO_SIMKL) }.logFailure("TvLauncher.InfoExterna", "simklArquivo").getOrNull()
            if (resp == null || resp.codigo !in 200..299) { Log.w(TAG, "Simkl arquivo $caminho: ${resp?.codigo}"); continue }
            // lerAte corta calado no limite: arquivo maior vira JSON quebrado e cai inteiro. Avisa para o limite ser revisto.
            if (resp.corpo.length >= MAX_ARQUIVO_SIMKL / 2 && resp.corpo.toByteArray().size >= MAX_ARQUIVO_SIMKL) {
                Log.w(TAG, "Simkl arquivo $caminho passou de $MAX_ARQUIVO_SIMKL bytes: ignorado"); continue
            }
            for ((k, v) in InfoExterna.lerArquivoSimkl(resp.corpo, serie)) r.putIfAbsent(k, v)
        }
        return r
    }

    private const val MAX_SIMKL_POR_NOITE = 400
    private const val MAX_ARQUIVO_SIMKL = 6_000_000

    /** Apaga a nota do Simkl de todos os títulos (fica o id, que é só identificador). Sem rede. */
    fun forgetSimkl(ctx: Context) {
        val app = ctx.applicationContext
        synchronized(InfoExternaCache.trava) {
            val m = InfoExternaCache.mapa(app)
            val com = m.filterValues { it.simklNota != null || it.simklEm > 0 }.keys.toList()
            if (com.isEmpty()) return
            // No lugar (sem [por]: não muda a ordem de quem sai primeiro), mas marcado, para a releitura não desfazer.
            for (ch in com) m[ch]?.let { m[ch] = it.copy(simklNota = null, simklEm = 0); InfoExternaCache.sujos.add(ch) }
            InfoExternaCache.gravar(app)
            Log.i(TAG, "Simkl: ${com.size} notas apagadas (sem conta)")
        }
    }
}
