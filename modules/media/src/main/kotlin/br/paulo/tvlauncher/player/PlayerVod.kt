package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.JsonEmFluxo
import br.paulo.tvlauncher.TrailerLink
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Player universal, filmes do Xtream (06/11/2026): catálogo, ficha e "continuar de onde parou". Só lógica pura (sem
 * Android), testada em PlayerVodTest. Quem baixa é o PlayerCarga; quem desenha, a FilmesActivity; quem toca, a VodActivity.
 *
 * Como nos canais, o endereço do vídeo leva usuário e senha (é o protocolo): por isso o Filme NÃO guarda endereço. Ele
 * é montado na hora de tocar (urlFilme), com a conta que fica cifrada, e o cache em disco fica sem senha.
 */
data class Filme(
    val id: String,          // stream_id no servidor
    val fonteId: String,     // de qual conta veio (FonteTv.id)
    val nome: String,
    val grupo: String = "",
    val capa: String = "",   // stream_icon (o pôster)
    val nota: Float? = null, // 0 a 10
    val ano: Int? = null,
    val extensao: String = "mp4",
    val adicionado: Long = 0, // segundos desde 1970 (quando entrou no servidor)
    val tmdb: Int? = null,   // id do TMDB, quando a lista manda ("tmdb"/"tmdb_id"; InfoExterna, 14/11/2026)
) {
    /** Chave única entre contas, para posição salva e favoritos. */
    val chave: String get() = "$fonteId:f$id"
}

data class FichaFilme(
    val sinopse: String = "",
    val elenco: String = "",
    val diretor: String = "",
    val trailer: String = "", // link do YouTube (youtube_trailer do Xtream), vazio = não tem
    val genero: String = "",
    val duracaoMin: Int? = null,
    val lancamento: String = "",
    val fundo: String = "",   // imagem larga (backdrop), se houver
    val cenas: List<String> = emptyList(),   // todas as imagens de cena (backdrop_path), para o card Filmes da HOME
    val tmdb: Int? = null,   // tmdb_id da ficha do Xtream (InfoExterna)
)

/** Onde o usuário parou: posição e duração em ms, e quando assistiu (ms desde 1970). */
data class Posicao(val ms: Long, val duracao: Long, val quando: Long)

object Vod {
    /** Tipo do vídeo no player (extra "tipo" da VodActivity e parte da chave das posições, VodActivity.chave): nunca mudar. */
    const val TYPE_MOVIE = "filme"
    const val TYPE_EPISODE = "episodio"
    const val MAX_FILMES = 30_000
    const val MAX_POSICOES = 1000             // filmes + episódios; ~60 KB de JSON (era 300; subiu para os "assistidos" durarem)
    const val MAX_INTERESSES = 500
    private const val MIN_RETOMAR = 60_000L      // menos de 1 min assistido: começa do zero
    private const val FIM = 0.95                 // passou de 95%: conta como visto em qualquer vídeo
    /**
     * Concluído pelo que FALTA, em minutos (14/11/2026, pedido do Paulo): os créditos de um filme passam fácil de 5%.
     * Filme: faltando menos de 10 min. Episódio: menos de 3 min. Para um vídeo curto não "concluir" na metade (um curta
     * de 15 min teria só 5 min vistos), a régua de minutos só vale depois de [MIN_FRACAO_MINUTOS] do vídeo.
     */
    const val FALTA_FILME_MS = 10 * 60_000L
    const val FALTA_EPISODIO_MS = 3 * 60_000L
    private const val MIN_FRACAO_MINUTOS = 0.7

    /** Chegou ao fim (concluído). Sem duração conhecida não dá para saber: não. */
    fun noFim(p: Posicao, episodio: Boolean = false): Boolean {
        if (p.duracao <= 0) return false
        if (p.ms >= p.duracao * FIM) return true
        val falta = if (episodio) FALTA_EPISODIO_MS else FALTA_FILME_MS
        return p.duracao - p.ms < falta && p.ms >= p.duracao * MIN_FRACAO_MINUTOS
    }

    private fun cod(v: String) = URLEncoder.encode(v, "UTF-8")

    fun urlCategoriasFilmes(conta: Xtream.Conta) = Xtream.urlApi(conta, "get_vod_categories")
    fun urlFilmes(conta: Xtream.Conta) = Xtream.urlApi(conta, "get_vod_streams")
    fun urlFichaFilme(conta: Xtream.Conta, id: String) = Xtream.urlApi(conta, "get_vod_info", mapOf("vod_id" to id))

    /** Extensão do arquivo: só letras/números curtos (o valor vem do servidor e entra no endereço). */
    fun extensaoSegura(e: String?): String = e?.trim()?.lowercase()?.takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "mp4"

    /**
     * Texto do campo, aparado; "" se faltar ou for null do JSON. Causa do ".null" no endereço: o optString do Android
     * devolve o TEXTO "null" para `"campo": null`. Aqui o null é tratado na origem (isNull), então um filme que de
     * fato se chama "null" continua valendo (igual a [Xtream]).
     */
    private fun texto(o: JSONObject, campo: String): String = if (o.isNull(campo)) "" else o.optString(campo, "").trim()

    fun urlFilme(conta: Xtream.Conta, f: Filme): String =
        "${conta.servidor}/movie/${cod(conta.usuario)}/${cod(conta.senha)}/${cod(f.id)}.${extensaoSegura(f.extensao)}"

    private val reAno = Regex("""[(\[]((?:19|20)\d{2})[)\]]""")

    /** Ano entre parênteses no nome ("Filme (2023)"), comum nas listas. */
    fun anoDoNome(nome: String): Int? = reAno.find(nome)?.groupValues?.get(1)?.toIntOrNull()

    /** Nome sem o ano e sem a sujeira de prefixo de país ("BR: ", "|PT| ") para a tela. */
    fun nomeLimpo(nome: String): String {
        // Cada expressão só roda se tem como casar (20/11/2026; ver as pré-checagens no Idioma): o ano exige "(" ou "[",
        // o prefixo de país exige ":", "|" ou "-", e o espaço repetido exige dois espaços seguidos. Mesmo resultado.
        var s = nome
        if (s.indexOf('(') >= 0 || s.indexOf('[') >= 0) s = s.replace(reAno, "")
        if (s.indexOf(':') >= 0 || s.indexOf('|') >= 0 || s.indexOf('-') >= 0) s = tiraPrefixoPais(s)
        if (Idioma.espacosSeguidos(s)) s = s.replace(reEspacos, " ")
        return s.trim().ifEmpty { nome.trim() }
    }

    /**
     * Nome para a tela quando o ano já aparece ao lado: além do [nomeLimpo], tira um ano solto no fim do nome SÓ se for o
     * próprio [ano] do título ("O Senhor dos Anéis: Os Anéis de Poder 2022" com ano 2022, visto na Sala em 16/11/2026).
     * "Mulher-Maravilha 1984" (ano 2020) e "1917" (nada antes do número) ficam como estão.
     */
    fun nomeTela(nome: String, ano: Int?): String {
        val limpo = nomeLimpo(nome)
        if (ano == null) return limpo
        // Nome de provedor traz espaço "duro" (NBSP) ou caractere invisível antes/depois do ano: o \s do Java não casa
        // com eles e o ano ficava no título ao lado do mesmo ano em "2026 · ★ 7,0" (item 619). Troca por espaço comum.
        val m = reAnoSolto.find(limpo.replace(reEspacoEstranho, " ").trim()) ?: return limpo
        if (m.groupValues[2].toIntOrNull() != ano) return limpo
        return m.groupValues[1].trimEnd(' ', '-', '–', ':', ',').ifEmpty { limpo }
    }
    private val reEspacoEstranho = Regex("[\\u00A0\\u2007\\u202F\\u3000\\u200B\\u200C\\u200D\\uFEFF]")
    private val reAnoSolto = Regex("""^(.*\S)\s+((?:19|20)\d{2})$""")

    // Compiladas uma vez (13/11/2026): antes eram 2 Regex novas a cada chamada, e nomeLimpo roda para cada card desenhado
    // e para cada filme na ordem por nome.
    private val rePrefixoPais = Regex("""^\s*([\[(|]?)([A-Z]{2,3})([\])|]?)\s*([:|\-])\s*""")

    // Siglas de país/idioma que as listas põem sem enfeite ("BR: Filme", "PT - Filme"). Sem enfeite, só estas saem: "CSI: Miami",
    // "FBI: Most Wanted" e "IT: Chapter Two" são títulos de verdade e perdiam a primeira palavra (10/12/2026). Com enfeite
    // ("[EN]", "|PT|", "(US)", "XX | ") qualquer sigla sai, como antes. "IT" fica de fora por ser também o filme.
    private val siglasDePais = setOf(
        "BR", "PT", "US", "UK", "GB", "EN", "ES", "FR", "DE", "NL", "PL", "RU", "TR", "AR", "LAT", "MX", "CA", "AU", "IN", "SE", "NO",
        "DK", "FI", "GR", "RO", "HU", "CZ", "BG", "AL", "PRT", "BRA", "USA", "EUA", "ENG", "POR", "SPA", "FRA", "GER", "ITA",
        // Etiquetas de qualidade/versão que as listas põem no lugar do país ("UHD- Filme", "DUB: Filme").
        "LEG", "DUB", "SD", "HD", "FHD", "UHD", "VIP",
    )

    private fun tiraPrefixoPais(s: String): String {
        val m = rePrefixoPais.find(s) ?: return s
        val enfeitado = m.groupValues[1].isNotEmpty() || m.groupValues[3].isNotEmpty() || m.groupValues[4] == "|"
        return if (enfeitado || m.groupValues[2] in siglasDePais) s.substring(m.range.last + 1) else s
    }
    private val reEspacos = Regex("""\s{2,}""")

    /**
     * Chave da ordem "nome": sem o prefixo de país, sem acento, minúscula. Calculada UMA vez por item (ver [ordenarPorNome]).
     */
    fun chaveNome(nome: String): String {
        val limpo = nomeLimpo(nome)
        val chave = PlayerFiltro.normalizar(limpo)
        // Sem nenhuma letra ou número (título só de símbolo), a chave ficaria vazia e o título iria para o TOPO da lista
        // (visto na Sala, 13/11/2026, com título coreano, antes de o normalizar guardar outras escritas): vai para o fim.
        // Título em outra escrita já tem chave própria e fica depois dos latinos (as letras dele vêm depois do "z").
        return chave.ifEmpty { "\uFFFF" + limpo.lowercase() }
    }

    /**
     * Ordena pela [chaveNome] calculando a chave uma vez por item. Medido na Sala em 13/11/2026: o `sortedBy { chave(it) }`
     * de antes refazia a chave a cada comparação (~2·n·log n vezes) e travou a tela por 112 s com 20.975 filmes.
     * Ordenação estável: o resultado é o mesmo de antes.
     */
    fun <T> ordenarPorNome(itens: List<T>, nome: (T) -> String): List<T> =
        itens.map { chaveNome(nome(it)) to it }.sortedBy { it.first }.map { it.second }

    /**
     * Nota que veio da lista (Xtream "rating"): só entre 0 e 10, e o 10 redondo não conta. Na Sala (teste 100%,
     * 24/11/2026) "Noturno" vinha com 10,0 da lista e a ficha, pelo Trakt/TMDB, dizia 7,6: média 10 é série nova com
     * meia dúzia de votos ou valor de enfeite da lista. Sem nota fica melhor que nota errada (a ficha traz a de fora).
     */
    fun notaDaLista(v: Double?): Float? = v?.toFloat()?.takeIf { it > 0f && it < 9.95f }

    private fun numero(o: JSONObject, chave: String): Double? = when (val v = o.opt(chave)) {
        is Number -> v.toDouble()
        is String -> v.trim().replace(',', '.').toDoubleOrNull()
        else -> null
    }

    fun lerFilmes(json: String, fonteId: String, categorias: List<Xtream.Categoria> = emptyList()): List<Filme> {
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return lerFilmes(Xtream.objetos(a), fonteId, categorias)
    }

    /** Igual, de um fluxo ([JsonEmFluxo]): para no máximo e não lê o resto. */
    fun lerFilmes(itens: Sequence<JSONObject>, fonteId: String, categorias: List<Xtream.Categoria> = emptyList()): List<Filme> {
        val grupos = categorias.associate { it.id to it.nome }
        val saida = ArrayList<Filme>()
        for (o in itens) {
            if (saida.size >= MAX_FILMES) break
            val id = o.opt("stream_id")?.toString()?.takeIf { it.isNotEmpty() && it != "null" } ?: continue
            val nome = texto(o, "name")
            if (nome.isEmpty()) continue
            val capa = texto(o, "stream_icon")
            saida += Filme(
                id = id, fonteId = fonteId, nome = nome,
                grupo = PlayerFiltro.grupoDoServidor(grupos[o.opt("category_id")?.toString()].orEmpty(), o.opt("is_adult")),
                capa = if (M3u.urlAceita(capa)) capa else "",
                nota = notaDaLista(numero(o, "rating")),
                ano = anoDoNome(nome) ?: numero(o, "year")?.toInt()?.takeIf { it in 1900..2100 },
                extensao = extensaoSegura(texto(o, "container_extension")),
                adicionado = numero(o, "added")?.toLong() ?: 0,
                tmdb = InfoExterna.tmdbDoXtream(o),
            )
        }
        return saida
    }

    /** get_vod_info: {info:{plot, cast, director, ...}, movie_data:{...}} ([XtreamInfo]). null sem o "info". */
    fun lerFicha(json: String): FichaFilme? {
        val raiz = XtreamJson.raiz(json) ?: return null
        val info = XtreamJson.info(raiz["info"]) ?: return null
        fun txt(v: String?) = XtreamJson.txt(v)
        val cenas = XtreamJson.cenas(info.backdropPath)
        val fundo = cenas.firstOrNull().orEmpty()
        val minutos = minutosDaFicha(info.durationSecs, txt(info.duration))
        return FichaFilme(
            sinopse = (txt(info.plot).ifEmpty { txt(info.description) }).take(1500),
            elenco = txt(info.cast).ifEmpty { txt(info.actors) }.take(300),
            diretor = txt(info.director).take(120),
            trailer = linkTrailer(txt(info.youtubeTrailer)),
            genero = txt(info.genre).take(120),
            duracaoMin = minutos?.takeIf { it in 1..1000 },
            lancamento = txt(info.releasedate).ifEmpty { txt(info.releaseDate) }.take(20),
            fundo = fundo,
            cenas = cenas,
            tmdb = XtreamJson.tmdb(info) ?: XtreamJson.tmdb(XtreamJson.info(raiz["movie_data"])),
        )
    }

    /** Imagens de cena no máximo (backdrop_path, [XtreamJson.cenas]); a HOME as passa no fundo do card (CapaAtalho). */
    const val MAX_CENAS = 4

    /** "01:52:30", "1:52" (h:mm), "1h 52min", "2 horas e 10 min" ou "112 min" -> minutos. */
    /**
     * Minutos da ficha: os segundos do painel valem só se derem 1 min ou mais. Painel que manda `duration_secs: 0`
     * (ou menos de 60) junto com `duration: "00:45:00"` caía em 0 e o texto nunca era lido (ficha sem duração).
     */
    fun minutosDaFicha(segundos: Double?, texto: String): Int? =
        segundos?.let { (it / 60).toInt() }?.takeIf { it > 0 } ?: duracaoTexto(texto)

    fun duracaoTexto(t: String): Int? {
        val partes = t.trim().split(':')
        if (partes.size == 3) return partes[0].trim().toIntOrNull()?.let { h -> (partes[1].trim().toIntOrNull() ?: 0) + h * 60 }
        // Duas partes: "1:52" é h:mm (filme não passa de 9 h); "52:30" é mm:ss.
        if (partes.size == 2) return partes[0].trim().toIntOrNull()?.let { a ->
            if (a <= 9) a * 60 + (partes[1].trim().toIntOrNull() ?: 0) else a
        }
        Regex("""(\d+)\s*h(?:oras?|rs?)?(?:\s*(?:e|and|,)?\s*(\d+))?""", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return null
            return h * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
        }
        return Regex("""(\d+)""").find(t)?.groupValues?.get(1)?.toIntOrNull()
    }

    /**
     * youtube_trailer do Xtream vira link do YouTube (11/11/2026, visto no 1 Play). O servidor manda só o código
     * ("dQw4w9WgXcQ") ou o link inteiro. Qualquer outra coisa = "" (não abrimos endereço desconhecido).
     */
    fun linkTrailer(valor: String): String = TrailerLink.normalizar(valor)   // 18/11/2026: embed/, shorts/ etc. também

    // ---------------------------------------------------------------- continuar de onde parou

    fun deveRetomar(p: Posicao?, episodio: Boolean = false): Boolean = p != null && p.ms >= MIN_RETOMAR && !noFim(p, episodio)

    /** Onde começar: a posição salva, voltando 5 s (para o usuário se situar), ou 0. */
    fun inicio(p: Posicao?, episodio: Boolean = false): Long = if (deveRetomar(p, episodio)) (p!!.ms - 5_000).coerceAtLeast(0) else 0

    /** Registra a posição; mantém só as MAX_POSICOES mais recentes. Visto até o fim = some do "continuar". */
    fun registrar(posicoes: Map<String, Posicao>, chave: String, p: Posicao): Map<String, Posicao> {
        val novo = LinkedHashMap(posicoes)
        novo[chave] = p
        if (novo.size <= MAX_POSICOES) return novo
        return novo.entries.sortedByDescending { it.value.quando }.take(MAX_POSICOES).associate { it.key to it.value }
    }

    /** "Continuar assistindo": os começados e não terminados, do mais recente para o mais velho. */
    fun continuar(filmes: List<Filme>, posicoes: Map<String, Posicao>): List<Filme> =
        filmes.filter { deveRetomar(posicoes[it.chave]) }.sortedByDescending { posicoes[it.chave]?.quando ?: 0 }

    // ---------------------------------------------------------------- assistidos e interesses (07/11/2026)

    /** Já assistiu o bastante para contar (1 min, a mesma régua do "continuar") ou viu até o fim. */
    fun assistido(p: Posicao?, episodio: Boolean = false): Boolean = p != null && (p.ms >= MIN_RETOMAR || finalizado(p, episodio))

    /** Chegou ao fim ([noFim]; ou a VodActivity gravou o fim): "Finalizado". Sem duração conhecida não dá para saber. */
    fun finalizado(p: Posicao?, episodio: Boolean = false): Boolean = p != null && noFim(p, episodio)

    /**
     * O número da etiqueta do pôster: null = sem etiqueta (nem começou); 0 = assistido, mas o servidor não deu a duração
     * (mostra só "Assistido"); 1 a 99 = quanto viu; 100 = Finalizado. Nunca mostra 100 sem ter terminado nem 0% falso.
     */
    fun progresso(p: Posicao?): Int? = when {
        !assistido(p) -> null
        finalizado(p) -> 100
        p!!.duracao <= 0 -> 0
        else -> (p.ms * 100 / p.duracao).toInt().coerceIn(1, 99)
    }

    /**
     * "Assistidos": só o que foi CONCLUÍDO (14/11/2026; antes era tudo com 1 min visto, e o começado já está no
     * Continuar), do mais recente para o mais velho.
     */
    fun assistidos(filmes: List<Filme>, posicoes: Map<String, Posicao>): List<Filme> =
        filmes.filter { finalizado(posicoes[it.chave]) }.sortedByDescending { posicoes[it.chave]?.quando ?: 0 }

    /**
     * "Marcar como assistido" à mão (OK segurado no pôster, 14/11/2026): grava a posição no fim. Sem duração conhecida,
     * grava 1 ms de 1 ms (conta como concluído pela régua dos 95%, e nunca como "continuar").
     */
    fun marcarAssistido(posicoes: Map<String, Posicao>, chave: String, agora: Long): Map<String, Posicao> {
        val d = posicoes[chave]?.duracao?.takeIf { it > 0 } ?: 1L
        return registrar(posicoes, chave, Posicao(d, d, agora))
    }

    /** "Tirar do Continuar" / "Marcar como não assistido": esquece a posição (volta a começar do zero). */
    fun esquecer(posicoes: Map<String, Posicao>, chave: String): Map<String, Posicao> = posicoes - chave

    /** Põe ou tira dos interesses (mesma regra dos favoritos de canais). Cheio = devolve o mesmo conjunto. */
    fun alternarInteresse(interesses: Set<String>, chave: String): Set<String> = when {
        chave in interesses -> interesses - chave
        interesses.size >= MAX_INTERESSES -> interesses
        else -> LinkedHashSet(interesses).apply { add(chave) }
    }

    /**
     * "Interesses" (filmes ou séries): o último adicionado primeiro.
     * O que saiu do catálogo some da lista, mas a chave fica guardada (volta se o servidor devolver o título).
     */
    fun <T> interesses(itens: List<T>, interesses: Set<String>, chaveDe: (T) -> String): List<T> {
        val porChave = itens.associateBy(chaveDe)
        return interesses.reversed().mapNotNull { porChave[it] }
    }

    fun posicoesParaJson(p: Map<String, Posicao>): String = JSONObject().apply {
        p.forEach { (k, v) -> put(k, JSONArray().put(v.ms).put(v.duracao).put(v.quando)) }
    }.toString()

    fun posicoesDeJson(texto: String?): Map<String, Posicao> {
        val o = runCatching { JSONObject(texto ?: return emptyMap()) }.getOrNull() ?: return emptyMap()
        val saida = LinkedHashMap<String, Posicao>()
        for (k in o.keys()) {
            val a = o.optJSONArray(k) ?: continue
            if (k.length > 200 || a.length() < 3) continue
            saida[k] = Posicao(a.optLong(0), a.optLong(1), a.optLong(2))
        }
        return saida
    }

    // ---------------------------------------------------------------- catálogo (categorias, ordem, busca)

    enum class Ordem { RECENTES, NOME, NOTA, ANO }

    /** [notasFora]: nota de 0 a 10 de fora (Trakt, InfoExterna) por chave; vale mais que a da lista. */
    fun ordenar(filmes: List<Filme>, ordem: Ordem, notasFora: Map<String, Float> = emptyMap()): List<Filme> = when (ordem) {
        Ordem.RECENTES -> filmes.sortedByDescending { it.adicionado }
        Ordem.NOME -> ordenarPorNome(filmes) { it.nome }
        Ordem.NOTA -> filmes.sortedByDescending { notasFora[it.chave] ?: it.nota ?: -1f }
        Ordem.ANO -> filmes.sortedByDescending { it.ano ?: 0 }
    }

    /** Busca no nome (mesma regra dos canais: sem acento, todas as palavras). */
    fun buscar(filmes: List<Filme>, termo: String, max: Int = 500): List<Filme> {
        val t = PlayerFiltro.normalizar(termo)
        if (t.isEmpty()) return emptyList()
        val palavras = t.split(' ')
        val nomes = nomesNormalizados(filmes)
        val achados = ArrayList<Filme>()
        for (i in filmes.indices) {
            if (achados.size >= max) break
            val n = nomes[i]
            if (palavras.all { n.contains(it) }) achados += filmes[i]
        }
        return achados
    }

    /**
     * Os nomes sem acento da lista, calculados UMA vez por lista (catálogo grande, 07/12/2026: a conta nova tem 22 mil
     * filmes e cada letra digitada normalizava os 22 mil nomes de novo; com acento, a normalização é a parte cara).
     * Vale enquanto a tela usa a mesma lista; a lista é referência fraca e a troca dela solta os nomes.
     */
    private class NomesDeLista(val lista: java.lang.ref.WeakReference<List<Filme>>, val nomes: Array<String>)
    @Volatile private var nomesDaBusca: NomesDeLista? = null
    private fun nomesNormalizados(filmes: List<Filme>): Array<String> {
        nomesDaBusca?.takeIf { it.lista.get() === filmes }?.let { return it.nomes }
        val nomes = Array(filmes.size) { PlayerFiltro.normalizar(filmes[it].nome) }
        nomesDaBusca = NomesDeLista(java.lang.ref.WeakReference(filmes), nomes)
        return nomes
    }

    /** Grupos com a contagem, em ordem alfabética do nome exibido ([ColunaRegras.ordenarAZ]). */
    fun grupos(filmes: List<Filme>): List<Pair<String, Int>> {
        val m = LinkedHashMap<String, Int>()
        filmes.forEach { m[it.grupo.trim()] = (m[it.grupo.trim()] ?: 0) + 1 }
        return ColunaRegras.ordenarAZ(m.entries.map { it.key to it.value })
    }

    // ---------------------------------------------------------------- cache (sem senha: o Filme não tem endereço)

    fun filmesParaJson(filmes: List<Filme>): String = JSONArray().apply {
        filmes.forEach { f ->
            put(JSONObject().put("i", f.id).put("n", f.nome).put("g", f.grupo).put("c", f.capa).put("r", f.nota?.toDouble() ?: 0.0)
                .put("a", f.ano ?: 0).put("e", f.extensao).put("d", f.adicionado).put("t", f.tmdb ?: 0))
        }
    }.toString()

    /**
     * Grava o cache aos poucos, um filme por vez (catálogo grande, 07/12/2026): montar o JSONArray inteiro e o texto
     * dele pesava ~30 MB de memória passageira com 22 mil filmes na TV de 32 bits. O formato é o mesmo de [filmesParaJson].
     */
    fun escreverFilmes(filmes: List<Filme>, w: java.io.Writer) {
        w.write("[")
        filmes.forEachIndexed { i, f ->
            if (i > 0) w.write(",")
            w.write("{\"i\":"); w.write(JSONObject.quote(f.id)); w.write(",\"n\":"); w.write(JSONObject.quote(f.nome))
            w.write(",\"g\":"); w.write(JSONObject.quote(f.grupo)); w.write(",\"c\":"); w.write(JSONObject.quote(f.capa))
            w.write(",\"r\":"); w.write((f.nota ?: 0f).toString()); w.write(",\"a\":"); w.write((f.ano ?: 0).toString())
            w.write(",\"e\":"); w.write(JSONObject.quote(f.extensao)); w.write(",\"d\":"); w.write(f.adicionado.toString())
            w.write(",\"t\":"); w.write((f.tmdb ?: 0).toString()); w.write("}")
        }
        w.write("]")
    }

    private fun filmeDoCache(o: JSONObject, fonteId: String, unico: (String) -> String): Filme? {
        val id = o.optString("i").ifEmpty { return null }
        return Filme(id, fonteId, o.optString("n"), unico(o.optString("g")), o.optString("c").takeIf { M3u.urlAceita(it) }.orEmpty(),
            o.optDouble("r", 0.0).toFloat().takeIf { it > 0f }, o.optInt("a").takeIf { it > 0 },
            unico(extensaoSegura(o.optString("e"))), o.optLong("d"), o.optInt("t").takeIf { it > 0 })
    }

    /** O mesmo vale para o texto e para o arquivo; o arquivo é lido sem montar a árvore JSON inteira. */
    fun filmesDeJson(texto: String?, fonteId: String): List<Filme> = lerCache(java.io.StringReader(texto ?: return emptyList()), fonteId)

    /** Lê o cache do disco aos poucos (catálogo grande: sem o texto de ~4 MB e a árvore de ~60 MB na memória). */
    fun filmesDeArquivo(arquivo: java.io.File, fonteId: String): List<Filme> =
        runCatching { arquivo.bufferedReader(Charsets.UTF_8).use { lerCache(it, fonteId) } }.getOrDefault(emptyList())

    private fun lerCache(r: java.io.Reader, fonteId: String): List<Filme> {
        // Uma só cópia da categoria e da extensão ("mkv") para todos, e não uma por filme (são dezenas contra milhares).
        val unicos = HashMap<String, String>()
        val unico = { t: String -> unicos.getOrPut(t) { t } }
        return runCatching {
            val saida = ArrayList<Filme>()
            for (o in JsonEmFluxo.objetos(r)) filmeDoCache(o, fonteId, unico)?.let { saida += it }
            saida
        }.getOrDefault(emptyList())   // cache estragado: vazio, como antes (baixa de novo)
    }
}
