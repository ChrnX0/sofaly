package br.paulo.tvlauncher.player

import android.content.Context
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.takeSafe
import org.json.JSONArray
import org.json.JSONObject

/**
 * O histórico que sobrevive à troca de conta IPTV (07/12/2026, visto na Sala: trocar a conta zerou o "Continuar" e os
 * "Assistidos" das séries).
 *
 * Porquê: o que a TV guarda (posicoes.json, series_ultimos.json, series_progresso.json) usa chaves da CONTA
 * ("<conta>:f<stream_id>"). Outra conta, ou a mesma conta apagada e posta de novo, tem outro id de conta e, em outro
 * provedor, outros stream_id: o histórico fica órfão e a tela começa do zero.
 * Para quê: quem troca de lista continua de onde parou e não perde o que já assistiu.
 * Como: um livro por perfil (historico_estavel.json) guarda o histórico por identidade do TÍTULO, não da conta: id do
 * TMDB quando a lista manda; senão o nome normalizado (o mesmo da ordem por nome) mais o ano; episódio = série + T×N.
 * Ele é copiado das posições a cada carga de catálogo e a cada ficha de série, e devolvido quando o MESMO título aparece
 * em outra conta. Regras que valem o teste:
 *  - cada conta recebe o histórico de fora UMA vez ([Entrada.recebeu]): quem tirou do Continuar depois não o vê voltar;
 *  - o que a própria conta já tem nunca é sobrescrito;
 *  - "tirar do Continuar"/"não visto" na conta de origem tira a entrada do livro (senão voltaria na conta nova);
 *  - nada aqui escreve no Trakt/Simkl, e a conta apagada só some do livro se a pessoa desfez o item.
 * Só lógica pura nas funções [filmes], [series] e [episodios]; a parte que lê e grava arquivos fica no fim.
 */
object HistoricoEstavel {
    const val MAX = 2000

    /** Uma coisa assistida (filme, série ou episódio), com o que identifica o título e o que a conta de origem sabia. */
    data class Entrada(
        val tipo: Char,                    // 'f' filme, 's' série, 'e' episódio
        val nomeChave: String,             // Vod.chaveNome do nome da tela (série, no caso do episódio)
        val ano: Int?, val tmdb: Int?,
        val origem: String,                // fonteId da conta de onde veio
        val chaveLocal: String,            // a chave na conta de origem (para saber se a pessoa desfez)
        val quando: Long,
        val recebeu: Set<String> = emptySet(),   // contas que já ganharam isto (a de origem não entra)
        val pos: Posicao? = null,          // filme e episódio
        val temporada: Int = 0, val numero: Int = 0,   // episódio
        val ultimo: UltimoEpisodio? = null, val progresso: ProgressoSerie? = null,   // série
    )

    /** Mesmo título? TMDB vale sozinho quando os dois têm; senão o nome, e o ano só barra quando os dois o têm e diferem. */
    fun casa(e: Entrada, nomeChave: String, ano: Int?, tmdb: Int?): Boolean {
        if (e.tmdb != null && tmdb != null) return e.tmdb == tmdb
        if (e.nomeChave != nomeChave) return false
        return e.ano == null || ano == null || e.ano == ano
    }

    fun nomeChave(nome: String, ano: Int?): String = Vod.chaveNome(Vod.nomeTela(nome, ano))
    fun anoDe(nome: String, ano: Int?): Int? = ano ?: Vod.anoDoNome(nome)

    private fun apelidos(tipo: Char, nomeChave: String, ano: Int?, tmdb: Int?, t: Int, n: Int): List<String> {
        val fim = "$t.$n"
        val l = ArrayList<String>(3)
        if (tmdb != null) l += "$tipo|t$tmdb|$fim"
        if (ano != null) l += "$tipo|n$nomeChave|$ano|$fim"
        l += "$tipo|n$nomeChave||$fim"
        return l
    }

    /** As entradas, achadas pelo TMDB, pelo nome+ano ou só pelo nome (conferido por [casa]). */
    class Livro(entradas: Collection<Entrada> = emptyList()) {
        private val porChave = LinkedHashMap<String, Entrada>()
        private val apelido = HashMap<String, String>()

        init { entradas.forEach { colocar(it) } }

        private fun chave(e: Entrada) = apelidos(e.tipo, e.nomeChave, e.ano, e.tmdb, e.temporada, e.numero).first()

        private fun colocar(e: Entrada) {
            val k = chave(e)
            porChave[k] = e
            for (a in apelidos(e.tipo, e.nomeChave, e.ano, e.tmdb, e.temporada, e.numero)) apelido[a] = k
        }

        fun achar(tipo: Char, nomeChave: String, ano: Int?, tmdb: Int?, t: Int = 0, n: Int = 0): Entrada? {
            for (a in apelidos(tipo, nomeChave, ano, tmdb, t, n)) {
                val e = apelido[a]?.let { porChave[it] } ?: continue
                if (casa(e, nomeChave, ano, tmdb)) return e
            }
            return null
        }

        fun gravar(e: Entrada) {
            achar(e.tipo, e.nomeChave, e.ano, e.tmdb, e.temporada, e.numero)?.let { remover(it) }
            colocar(e)
        }

        fun remover(e: Entrada) {
            val k = chave(e)
            if (porChave[k] != e) return
            porChave.remove(k)
            for (a in apelidos(e.tipo, e.nomeChave, e.ano, e.tmdb, e.temporada, e.numero)) if (apelido[a] == k) apelido.remove(a)
        }

        fun todas(): List<Entrada> = porChave.values.toList()
        /** Mais novas primeiro, até [MAX]. */
        fun lista(): List<Entrada> = porChave.values.sortedByDescending { it.quando }.take(MAX)
    }

    /** Os títulos do catálogo achados por TMDB e por nome (calculado uma vez por passada). */
    private class Indice<T>(itens: List<T>, private val nome: (T) -> String, private val ano: (T) -> Int?, private val tmdb: (T) -> Int?) {
        private val porTmdb = HashMap<Int, MutableList<T>>()
        private val porNome = HashMap<String, MutableList<T>>()
        init {
            for (i in itens) {
                tmdb(i)?.let { porTmdb.getOrPut(it) { ArrayList(1) } += i }
                porNome.getOrPut(nome(i)) { ArrayList(1) } += i
            }
        }
        fun de(e: Entrada): List<T> = ((e.tmdb?.let { porTmdb[it] }.orEmpty()) + porNome[e.nomeChave].orEmpty()).distinct()
            .filter { casa(e, nome(it), ano(it), tmdb(it)) }
    }

    /** Resultado de uma passada: o livro mudou? e o que gravar nas posições/continuar da conta. */
    class Passada<T>(val mudou: Boolean, val novos: T)

    // ------------------------------------------------------------------ filmes

    /**
     * [catalogo]: os filmes de todas as contas de agora. Guarda no livro o que a pessoa assistiu e devolve as posições
     * a gravar nos filmes de outra conta que são o mesmo título.
     */
    fun filmes(livro: Livro, catalogo: List<Filme>, posicoes: Map<String, Posicao>): Passada<Map<String, Posicao>> {
        if (catalogo.isEmpty()) return Passada(false, emptyMap())
        var mudou = false
        val porChave = catalogo.associateBy { it.chave }
        val fontes = catalogo.mapTo(HashSet()) { it.fonteId }
        // 1) guardar o que a conta sabe (e esquecer o que a pessoa desfez)
        for ((k, p) in posicoes) {
            val f = porChave[k] ?: continue
            if (!Vod.assistido(p)) continue
            val nome = nomeChave(f.nome, f.ano); val ano = anoDe(f.nome, f.ano)
            val atual = livro.achar('f', nome, ano, f.tmdb)
            if (atual != null && atual.origem != f.fonteId && atual.quando > p.quando) continue   // o de outra conta é mais novo
            val nova = Entrada('f', nome, ano, f.tmdb ?: atual?.tmdb, f.fonteId, k, p.quando,
                recebeu = (atual?.recebeu.orEmpty() + listOfNotNull(atual?.origem)) - f.fonteId, pos = p)
            if (atual == null || atual.pos != p || atual.origem != f.fonteId) { livro.gravar(nova); mudou = true }
        }
        for (e in livro.todas()) {
            if (e.tipo != 'f' || e.origem !in fontes || e.chaveLocal !in porChave || posicoes[e.chaveLocal] != null) continue
            livro.remover(e); mudou = true
        }
        // 2) devolver aos filmes de outra conta
        val novos = HashMap<String, Posicao>()
        val pendentes = livro.todas().filter { it.tipo == 'f' && it.pos != null && fontes.any { f -> f != it.origem && f !in it.recebeu } }
        if (pendentes.isNotEmpty()) {
            val indice = Indice(catalogo, { nomeChave(it.nome, it.ano) }, { anoDe(it.nome, it.ano) }, { it.tmdb })
            for (e in pendentes) {
                val alvos = indice.de(e).filter { it.fonteId != e.origem && it.fonteId !in e.recebeu }
                if (alvos.isEmpty()) continue
                for (f in alvos) if (posicoes[f.chave] == null) novos[f.chave] = e.pos!!
                livro.gravar(e.copy(recebeu = e.recebeu + alvos.map { it.fonteId }))
                mudou = true
            }
        }
        return Passada(mudou, novos)
    }

    // ------------------------------------------------------------------ séries (continuar e assistidos)

    class SeriesNovas(val ultimos: Map<String, UltimoEpisodio>, val progresso: Map<String, ProgressoSerie>) {
        fun vazio() = ultimos.isEmpty() && progresso.isEmpty()
    }

    fun series(livro: Livro, catalogo: List<Serie>, ultimos: Map<String, UltimoEpisodio>, progresso: Map<String, ProgressoSerie>): Passada<SeriesNovas> {
        if (catalogo.isEmpty()) return Passada(false, SeriesNovas(emptyMap(), emptyMap()))
        var mudou = false
        val fontes = catalogo.mapTo(HashSet()) { it.fonteId }
        val porChave = catalogo.associateBy { it.chave }
        for (s in catalogo) {
            val u = ultimos[s.chave]; val p = progresso[s.chave]?.takeIf { it.vistos > 0 || it.concluidaCom > 0 }
            if (u == null && p == null) continue
            val nome = nomeChave(s.nome, s.ano); val ano = anoDe(s.nome, s.ano)
            val quando = u?.quando ?: 0L
            val atual = livro.achar('s', nome, ano, s.tmdb)
            if (atual != null && atual.origem != s.fonteId && atual.quando > quando && u != null) continue
            val nova = Entrada('s', nome, ano, s.tmdb ?: atual?.tmdb, s.fonteId, s.chave, u?.quando ?: atual?.quando ?: 0L,
                recebeu = (atual?.recebeu.orEmpty() + listOfNotNull(atual?.origem)) - s.fonteId, ultimo = u, progresso = p)
            if (atual == null || atual.ultimo != u || atual.progresso != p || atual.origem != s.fonteId) { livro.gravar(nova); mudou = true }
        }
        for (e in livro.todas()) {
            if (e.tipo != 's' || e.origem !in fontes || e.chaveLocal !in porChave) continue
            if (ultimos[e.chaveLocal] != null || progresso[e.chaveLocal]?.let { it.vistos > 0 || it.concluidaCom > 0 } == true) continue
            livro.remover(e); mudou = true
        }
        val novosU = HashMap<String, UltimoEpisodio>(); val novosP = HashMap<String, ProgressoSerie>()
        val pendentes = livro.todas().filter { it.tipo == 's' && fontes.any { f -> f != it.origem && f !in it.recebeu } }
        if (pendentes.isNotEmpty()) {
            val indice = Indice(catalogo, { nomeChave(it.nome, it.ano) }, { anoDe(it.nome, it.ano) }, { it.tmdb })
            for (e in pendentes) {
                val alvos = indice.de(e).filter { it.fonteId != e.origem && it.fonteId !in e.recebeu }
                if (alvos.isEmpty()) continue
                for (s in alvos) {
                    // O id do episódio é o da conta de origem: a ficha acha o episódio por T×N (Series.sugestao).
                    if (ultimos[s.chave] == null) e.ultimo?.let { novosU[s.chave] = it }
                    if (progresso[s.chave] == null) e.progresso?.let { novosP[s.chave] = it }
                }
                livro.gravar(e.copy(recebeu = e.recebeu + alvos.map { it.fonteId }))
                mudou = true
            }
        }
        return Passada(mudou, SeriesNovas(novosU, novosP))
    }

    // ------------------------------------------------------------------ episódios (com a ficha aberta)

    /**
     * Com a ficha da série aberta (só ela conhece os episódios): guarda os episódios vistos e devolve as posições dos
     * episódios desta conta que a outra conta já tinha visto (mesma temporada e número).
     */
    fun episodios(livro: Livro, serie: Serie, ficha: FichaSerie, posicoes: Map<String, Posicao>): Passada<Map<String, Posicao>> {
        var mudou = false
        val nome = nomeChave(serie.nome, serie.ano); val ano = anoDe(serie.nome, serie.ano); val tmdb = serie.tmdb ?: ficha.tmdb
        val novos = HashMap<String, Posicao>()
        for ((t, eps) in ficha.temporadas) for (ep in eps) {
            val k = ep.chave(serie.fonteId)
            val p = posicoes[k]
            val atual = livro.achar('e', nome, ano, tmdb, t, ep.numero)
            if (p != null) {
                if (!Vod.assistido(p, episodio = true)) continue
                if (atual != null && atual.origem != serie.fonteId && atual.quando > p.quando) continue
                if (atual == null || atual.pos != p || atual.origem != serie.fonteId) {
                    livro.gravar(Entrada('e', nome, ano, tmdb ?: atual?.tmdb, serie.fonteId, k, p.quando,
                        recebeu = (atual?.recebeu.orEmpty() + listOfNotNull(atual?.origem)) - serie.fonteId, pos = p, temporada = t, numero = ep.numero))
                    mudou = true
                }
            } else if (atual != null) {
                if (atual.origem == serie.fonteId) { livro.remover(atual); mudou = true }   // a pessoa desfez
                else if (serie.fonteId !in atual.recebeu && atual.pos != null) {
                    novos[k] = atual.pos
                    livro.gravar(atual.copy(recebeu = atual.recebeu + serie.fonteId)); mudou = true
                }
            }
        }
        return Passada(mudou, novos)
    }

    // ------------------------------------------------------------------ JSON

    fun paraJson(entradas: List<Entrada>): String = JSONArray().apply {
        for (e in entradas.take(MAX)) put(JSONObject().apply {
            put("t", e.tipo.toString()); put("n", e.nomeChave.takeSafe(120)); put("a", e.ano ?: 0); put("d", e.tmdb ?: 0)
            put("o", e.origem); put("c", e.chaveLocal.take(80)); put("q", e.quando)
            if (e.recebeu.isNotEmpty()) put("r", JSONArray(e.recebeu.toList()))
            e.pos?.let { put("p", JSONArray().put(it.ms).put(it.duracao).put(it.quando)) }
            if (e.tipo == 'e') put("te", e.temporada).put("ne", e.numero)
            e.ultimo?.let { put("u", JSONArray().put(it.episodioId).put(it.temporada).put(it.numero).put(it.titulo.takeSafe(120)).put(it.extensao).put(it.quando)) }
            e.progresso?.let { put("g", JSONArray().put(it.vistos).put(it.total).put(it.atualizada).put(it.concluidaCom).put(it.temporadasConcluida).put(it.temporadas)) }
        })
    }.toString()

    fun deJson(texto: String?): List<Entrada> {
        val a = runCatching { JSONArray(texto ?: return emptyList()) }.getOrNull() ?: return emptyList()
        val saida = ArrayList<Entrada>()
        for (i in 0 until a.length()) {
            val o = a.optJSONObject(i) ?: continue
            val tipo = o.optText("t").singleOrNull()?.takeIf { it in "fse" } ?: continue
            val nome = o.optText("n").ifEmpty { continue }
            val p = o.optJSONArray("p")?.takeIf { it.length() >= 3 }?.let { Posicao(it.optLong(0), it.optLong(1), it.optLong(2)) }
            val u = o.optJSONArray("u")?.takeIf { it.length() >= 6 }?.let {
                UltimoEpisodio(it.optText(0), it.optInt(1), it.optInt(2), it.optText(3), Vod.extensaoSegura(it.optText(4)), it.optLong(5))
            }?.takeIf { it.episodioId.isNotEmpty() }
            val g = o.optJSONArray("g")?.takeIf { it.length() >= 6 }?.let {
                ProgressoSerie(it.optInt(0), it.optInt(1), it.optLong(2), it.optInt(3), it.optInt(4), it.optInt(5))
            }
            val r = o.optJSONArray("r")?.let { ra -> (0 until ra.length()).map { ra.optText(it) }.filter { s -> s.isNotEmpty() }.toSet() }.orEmpty()
            saida += Entrada(tipo, nome, o.optInt("a").takeIf { it > 0 }, o.optInt("d").takeIf { it > 0 }, o.optText("o"), o.optText("c"),
                o.optLong("q"), r, p, o.optInt("te"), o.optInt("ne"), u, g)
        }
        return saida
    }

    // ------------------------------------------------------------------ arquivos (fora da thread da tela)

    @Volatile private var assinaturaFilmes = 0
    @Volatile private var assinaturaSeries = 0

    /** A cada carga do catálogo de filmes (PlayerCarga.filmes). Barato quando nada mudou (mesma assinatura). */
    @Synchronized
    fun reconciliarFilmes(ctx: Context, catalogo: List<Filme>) {
        if (catalogo.isEmpty()) return
        runCatching {
            val posicoes = PlayerArmazem.posicoes(ctx)
            val ass = 31 * (31 * posicoes.hashCode() + catalogo.size) + PlayerArmazem.assinaturaLivro(ctx)
            if (ass == assinaturaFilmes) return
            val livro = Livro(PlayerArmazem.historicoEstavel(ctx))
            val r = filmes(livro, catalogo, posicoes)
            // As posições primeiro: se a gravação falhar, o livro não marca a conta como já servida.
            if (r.novos.isNotEmpty()) PlayerArmazem.mudarPosicoes(ctx) { m -> r.novos.filterKeys { it !in m }.let { if (it.isEmpty()) m else m + it } }
            if (r.mudou) PlayerArmazem.definirHistoricoEstavel(ctx, livro.lista())
            assinaturaFilmes = 31 * (31 * PlayerArmazem.posicoes(ctx).hashCode() + catalogo.size) + PlayerArmazem.assinaturaLivro(ctx)
        }.onFailure { android.util.Log.w("TvLauncher.Historico", "filmes: ${it.javaClass.simpleName}") }
    }

    @Synchronized
    fun reconciliarSeries(ctx: Context, catalogo: List<Serie>) {
        if (catalogo.isEmpty()) return
        runCatching {
            val ultimos = PlayerArmazem.ultimosEpisodios(ctx); val progresso = PlayerArmazem.progressoSeries(ctx)
            val ass = 31 * (31 * (31 * ultimos.hashCode() + progresso.hashCode()) + catalogo.size) + PlayerArmazem.assinaturaLivro(ctx)
            if (ass == assinaturaSeries) return
            val livro = Livro(PlayerArmazem.historicoEstavel(ctx))
            val r = series(livro, catalogo, ultimos, progresso)
            if (!r.novos.vazio()) {
                if (r.novos.ultimos.isNotEmpty()) PlayerArmazem.definirUltimosEpisodios(ctx, PlayerArmazem.ultimosEpisodios(ctx).let { m -> m + r.novos.ultimos.filterKeys { it !in m } })
                if (r.novos.progresso.isNotEmpty()) PlayerArmazem.definirProgressoSeries(ctx, PlayerArmazem.progressoSeries(ctx).let { m -> m + r.novos.progresso.filterKeys { it !in m } })
            }
            if (r.mudou) PlayerArmazem.definirHistoricoEstavel(ctx, livro.lista())
            assinaturaSeries = 31 * (31 * (31 * PlayerArmazem.ultimosEpisodios(ctx).hashCode() + PlayerArmazem.progressoSeries(ctx).hashCode()) + catalogo.size) + PlayerArmazem.assinaturaLivro(ctx)
        }.onFailure { android.util.Log.w("TvLauncher.Historico", "séries: ${it.javaClass.simpleName}") }
    }

    /**
     * Com a ficha aberta: guarda os episódios vistos e grava nos desta conta os que outra conta já tinha visto.
     * Devolve o que gravou (a tela soma ao que tem na memória).
     */
    @Synchronized
    fun episodios(ctx: Context, serie: Serie, ficha: FichaSerie): Map<String, Posicao> = runCatching {
        val livro = Livro(PlayerArmazem.historicoEstavel(ctx))
        val r = episodios(livro, serie, ficha, PlayerArmazem.posicoes(ctx))
        if (r.novos.isNotEmpty()) PlayerArmazem.mudarPosicoes(ctx) { m -> r.novos.filterKeys { it !in m }.let { if (it.isEmpty()) m else m + it } }
        if (r.mudou) PlayerArmazem.definirHistoricoEstavel(ctx, livro.lista())
        r.novos
    }.getOrElse { android.util.Log.w("TvLauncher.Historico", "episódios: ${it.javaClass.simpleName}"); emptyMap() }

    /**
     * A conta vai ser apagada: antes de o cache do catálogo dela sumir, copia o histórico dela para o livro (é a última
     * hora em que os títulos dela são conhecidos). Chamado pelo PlayerArmazem.apagar.
     */
    fun arquivar(ctx: Context, filmes: List<Filme>, series: List<Serie>) {
        runCatching {
            val posicoes = PlayerArmazem.posicoes(ctx)
            val livro = Livro(PlayerArmazem.historicoEstavel(ctx))
            val a = filmes(livro, filmes, posicoes)
            val b = series(livro, series, PlayerArmazem.ultimosEpisodios(ctx), PlayerArmazem.progressoSeries(ctx))
            if (a.mudou || b.mudou) PlayerArmazem.definirHistoricoEstavel(ctx, livro.lista())
        }.onFailure { android.util.Log.w("TvLauncher.Historico", "arquivar: ${it.javaClass.simpleName}") }
    }
}
