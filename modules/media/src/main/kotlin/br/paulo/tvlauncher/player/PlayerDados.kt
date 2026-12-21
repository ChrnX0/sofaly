package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.TvDeVolta
import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONObject

/**
 * Player universal, passo 2 (06/11/2026): as contas (fontes) do player e a conversão para JSON, para guardar em
 * arquivo. Só lógica pura, testada em PlayerDadosTest. Quem cifra e grava na TV é o PlayerArmazem.
 */
data class FonteTv(
    val id: String,               // gerado na criação, nunca muda (nome dos arquivos de cache)
    val nome: String,             // o que aparece para o usuário ("Lista da casa")
    val tipo: String,             // TIPO_M3U ou TIPO_XTREAM
    val endereco: String,         // M3U: o link da lista. Xtream: o servidor (já normalizado)
    val usuario: String = "",     // só Xtream
    val senha: String = "",       // só Xtream
    val guia: String = "",        // link XMLTV opcional (vazio = o da própria lista/conta, se houver)
    // Só Xtream (11/11/2026, visto no 1 Play): outros endereços do MESMO painel. Se o principal não responde, o
    // PlayerCarga tenta estes, e o que funcionou passa a ser o principal (PlayerArmazem.promoverServidor).
    val reservas: List<String> = emptyList(),
    // Segundo guia (ideia 15, 14/11/2026): link XMLTV EXTRA opcional. Só preenche os canais que ficaram sem programação
    // no guia principal (casados pelo id ou pelo nome normalizado, ver GuiaExtra).
    val guiaExtra: String = "",
) {
    companion object {
        const val TIPO_M3U = "m3u"
        const val TIPO_XTREAM = "xtream"
    }

    val xtream: Xtream.Conta? get() = if (tipo == TIPO_XTREAM) Xtream.Conta(endereco, usuario, senha) else null

    /** Só o nome do servidor, sem caminho, usuário ou senha: é o que pode aparecer em tela e em log. */
    val servidorVisivel: String get() = endereco.substringAfter("://").substringBefore('/').substringBefore('?').substringAfter('@')
}

object PlayerDados {
    /**
     * Abertura a frio (#1595): abre só com as contas que já têm lista guardada? Só quando ALGUMA tem, porque aí há canais
     * para mostrar já e a outra entra pela atualização em segundo plano. Sem lista guardada em nenhuma (1º uso, ou uma
     * conta só e sem cache) devolve false: baixa na frente, com o "Carregando os canais…" na tela, e nunca abre vazio.
     */
    fun abreSoComCache(aceitarVencida: Boolean, forcar: Boolean, contaTemCache: List<Boolean>): Boolean =
        aceitarVencida && !forcar && contaTemCache.any { it }

    /**
     * A conta que serve de verdade os filmes e séries de [f] (07/12/2026): se o servidor de [f] está fora do ar ([fora] = ids
     * das contas com aviso) e há outra conta Xtream com o MESMO usuário e senha que não está fora (o provedor mudou de
     * endereço e a pessoa cadastrou a nova), é essa. O id do filme/série é o do provedor, o mesmo nas duas. Senão, a própria. Pura.
     */
    fun contaEfetiva(f: FonteTv, todas: List<FonteTv>, fora: Set<String>): FonteTv =
        if (f.tipo != FonteTv.TIPO_XTREAM || f.id !in fora) f
        else todas.firstOrNull { it.id != f.id && it.id !in fora && it.tipo == FonteTv.TIPO_XTREAM && it.usuario == f.usuario && it.senha == f.senha } ?: f

    /** Valida e monta uma fonte nova. Devolve o erro em texto para o usuário, ou a fonte pronta. */
    /** Até 3 servidores reserva, separados por vírgula, espaço ou linha. Algum inválido = erro (melhor que sumir calado). */
    fun lerReservas(texto: String, principal: String): Result<List<String>> {
        val partes = texto.split(',', ' ', '\n', ';').map { it.trim() }.filter { it.isNotEmpty() }
        val saida = ArrayList<String>()
        for (p in partes) {
            val s = Xtream.normalizarServidor(p) ?: return Result.failure(IllegalArgumentException("servidor reserva inválido: ${p.take(60)}"))
            if (s != principal && s !in saida) saida += s
        }
        if (saida.size > 3) return Result.failure(IllegalArgumentException("no máximo 3 servidores reserva"))
        return Result.success(saida)
    }

    fun criar(id: String, nome: String, tipo: String, endereco: String, usuario: String = "", senha: String = "", guia: String = "",
              reservas: String = "", guiaExtra: String = ""): Result<FonteTv> {
        val guiaLimpo = guia.trim()
        if (guiaLimpo.isNotEmpty() && !M3u.urlAceita(guiaLimpo)) return Result.failure(IllegalArgumentException("o link do guia precisa começar com http:// ou https://"))
        val extraLimpo = guiaExtra.trim()
        if (extraLimpo.isNotEmpty() && !M3u.urlAceita(extraLimpo)) return Result.failure(IllegalArgumentException("o link do guia extra precisa começar com http:// ou https://"))
        val nomeLimpo = nome.trim().take(40)
        return when (tipo) {
            FonteTv.TIPO_M3U -> {
                val u = endereco.trim()
                if (!M3u.urlAceita(u)) Result.failure(IllegalArgumentException("o link da lista precisa começar com http:// ou https://"))
                else Result.success(FonteTv(id, nomeLimpo.ifEmpty { "Lista" }, tipo, u, guia = guiaLimpo, guiaExtra = extraLimpo))
            }
            FonteTv.TIPO_XTREAM -> {
                val s = Xtream.normalizarServidor(endereco)
                when {
                    s == null -> Result.failure(IllegalArgumentException("servidor inválido"))
                    usuario.isBlank() || senha.isEmpty() -> Result.failure(IllegalArgumentException("falta usuário ou senha"))
                    else -> lerReservas(reservas, s).map { r -> FonteTv(id, nomeLimpo.ifEmpty { "Conta" }, tipo, s, usuario.trim(), senha, guiaLimpo, r, extraLimpo) }
                }
            }
            else -> Result.failure(IllegalArgumentException("tipo desconhecido: use m3u ou xtream"))
        }
    }

    fun fontesParaJson(fontes: List<FonteTv>): String = JSONArray().apply {
        fontes.forEach { f ->
            put(JSONObject().put("id", f.id).put("nome", f.nome).put("tipo", f.tipo).put("endereco", f.endereco)
                .put("usuario", f.usuario).put("senha", f.senha).put("guia", f.guia).put("reservas", JSONArray(f.reservas)).put("guiaExtra", f.guiaExtra))
        }
    }.toString()

    fun fontesDeJson(texto: String?): List<FonteTv> {
        val a = runCatching { JSONArray(texto ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optText("id"); val tipo = o.optText("tipo"); val end = o.optText("endereco")
            if (id.isEmpty() || end.isEmpty() || (tipo != FonteTv.TIPO_M3U && tipo != FonteTv.TIPO_XTREAM)) null
            else FonteTv(id, o.optText("nome"), tipo, end, o.optText("usuario"), o.optText("senha"), o.optText("guia"),
                o.optJSONArray("reservas")?.let { r -> (0 until r.length()).mapNotNull { j -> r.optText(j).takeIf { M3u.urlAceita(it) } } }.orEmpty().take(3),
                o.optText("guiaExtra").takeIf { M3u.urlAceita(it) }.orEmpty())
        }
    }

    // ---- cache dos canais (arquivo por fonte). Numa conta Xtream o endereço do vídeo leva usuário e senha
    // (ver Xtream.urlCanal), então o cache guarda só o número do canal no servidor, e o endereço é remontado na leitura
    // com a conta, que fica cifrada. Assim a senha nunca está em texto puro no disco.

    /**
     * O cache de canais desta conta sai sem nenhum endereço de vídeo (só a conta Xtream, que remonta o endereço na leitura)?
     * Lista M3U guarda o endereço de cada canal como veio, e numa lista de revenda (get.php?username=...) ele leva usuário
     * e senha no caminho (http://host/U/P/123): esse cache é segredo e nunca vai para o pen drive (PlayerArmazem.arquivoCanais).
     */
    fun cacheSemSegredo(fonte: FonteTv): Boolean = fonte.tipo == FonteTv.TIPO_XTREAM

    fun canaisParaJson(canais: List<Canal>, fonte: FonteTv): String = JSONArray().apply {
        canais.forEach { c ->
            val url = if (cacheSemSegredo(fonte)) "" else c.url
            put(JSONObject().put("id", c.id).put("nome", c.nome).put("n", c.numero).put("g", c.grupo).put("logo", c.logo)
                .put("url", url).put("guia", c.guiaId).put("ua", c.agenteUsuario).put("arq", c.arquivoDias)
                .apply { if (c.adicionado > 0) put("add", c.adicionado) }
                .apply { if (c.droppedGuideId.isNotEmpty()) put("dg", c.droppedGuideId) })
        }
    }.toString()

    fun canaisDeJson(texto: String?, fonte: FonteTv): List<Canal> {
        val a = runCatching { JSONArray(texto ?: return emptyList()) }.getOrNull() ?: return emptyList()
        return canaisDeArray(a, fonte)
    }

    /**
     * Um canal como está no cache da conta, antes de remontar o endereço com a conta Xtream: os mesmos campos do JSON
     * ([canaisParaJson]) e da cópia binária ([CatalogBin.lerCanais], 15/12/2026). As duas leituras passam por
     * [canaisDeGuardados], então a regra (endereço, TV de volta, ids antigos, guia repetido) é uma só.
     */
    data class CanalGuardado(
        val id: String, val nome: String, val numero: Int, val grupo: String, val logo: String, val url: String,
        val guia: String, val ua: String, val arq: Int, val add: Long, val dg: String,
    )

    /** Os canais do JSON do cache como estão guardados (item que não é objeto fica de fora, como sempre). */
    fun guardadosDeArray(a: JSONArray): List<CanalGuardado> = (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        CanalGuardado(o.optText("id"), o.optText("nome"), o.optInt("n"), o.optText("g"), o.optText("logo"),
            o.optText("url"), o.optText("guia"), o.optText("ua"), o.optInt("arq"), o.optLong("add"), o.optText("dg"))
    }

    /** Converte a lista já aberta. Quem precisa saber que o texto NÃO era uma lista abre o [JSONArray] e chama esta (sem ler duas vezes). */
    fun canaisDeArray(a: JSONArray, fonte: FonteTv): List<Canal> = canaisDeGuardados(guardadosDeArray(a), fonte)

    /**
     * [tempos], se vier: recebe os ms de [0] montar endereços e canais e [1] limpar o guia repetido (SharedGuideId), para o
     * log da abertura dizer qual parte pesa. [guiaLimpo]: a lista guardada já saiu limpa pela regra atual (marca da cópia
     * binária, [CatalogBin.lerCanaisComGuia]); a limpeza é pulada só se nenhum canal ficou de fora aqui (sem um "dono",
     * os outros do mesmo id perderiam o guia, então a lista menor tem de ser limpa de novo).
     */
    fun canaisDeGuardados(guardados: List<CanalGuardado>, fonte: FonteTv, tempos: LongArray? = null, guiaLimpo: Boolean = false): List<Canal> {
        val t0 = System.nanoTime()
        val conta = fonte.xtream
        // Xtream: o começo do endereço é o mesmo em todos os canais; feito e conferido uma vez. Aceito o começo, o
        // endereço inteiro também é (o resto é o id codificado, sem espaço, e ".ts"); senão confere canal a canal.
        val prefixo = conta?.let { Xtream.prefixoCanal(it) }
        val prefixoAceito = prefixo != null && M3u.urlAceita(prefixo)
        val lidos = guardados.mapNotNull { g ->
            val id = g.id
            // Xtream: id "x123" -> stream 123. Sem conta (fonte M3U), vale o endereço guardado.
            val url = if (prefixo != null) id.removePrefix("x").takeIf { id.startsWith("x") && it.isNotEmpty() }?.let { Xtream.urlCanal(prefixo, it) }
                else g.url
            if (url == null || (!prefixoAceito && !M3u.urlAceita(url))) null
            else Canal(id, g.nome, g.numero, g.grupo, g.logo, url, g.guia, g.ua, TvDeVolta.dias(g.arq), g.add.coerceAtLeast(0), g.dg)
        }
        val t1 = System.nanoTime()
        val saida = montarIds(lidos, conta != null, pularGuia = guiaLimpo && lidos.size == guardados.size)
        if (tempos != null && tempos.size >= 2) { tempos[0] = (t1 - t0) / 1_000_000; tempos[1] = (System.nanoTime() - t1) / 1_000_000 }
        return saida
    }

    /**
     * A lista guardada já está limpa do guia repetido? Limpar só olha nome, grupo e guia, então confere com canais de só
     * esses campos (15/12/2026; chamada em segundo plano, ao gravar a cópia binária).
     */
    fun guiaJaLimpo(guardados: List<CanalGuardado>): Boolean {
        val canais = guardados.map { Canal(it.id, it.nome, it.numero, it.grupo, url = "", guiaId = it.guia, droppedGuideId = it.dg) }
        val limpos = SharedGuideId.clean(canais)
        return limpos === canais || limpos.indices.all { limpos[it].guiaId == canais[it].guiaId && limpos[it].droppedGuideId == canais[it].droppedGuideId }
    }

    private fun montarIds(lidos: List<Canal>, xtream: Boolean, pularGuia: Boolean = false): List<Canal> {
        val limpar = { l: List<Canal> -> if (pularGuia) l else SharedGuideId.clean(l) }
        // Cache gravado antes do id estável (player-8) ainda tem a URL como id: refaz os ids do mesmo jeito que M3u.ler,
        // senão o favorito migrado não acharia o canal por até 12 h (validade do cache).
        if (xtream || lidos.none { IdCanal.pareceUrl(it.id) }) return limpar(lidos)
        // O id é refeito com o tvg-id ORIGINAL (IdCanal.estavel usa o guiaId): o guia repetido só é limpo depois.
        return limpar(M3u.desduplicarIds(lidos.map { c ->
            // "Canal N" é o nome de reserva de canal sem nome (M3u.ler): o id dele é o resumo da URL, como na lista nova.
            val nome = if (c.nome == "Canal ${c.numero}") "" else c.nome
            c.copy(id = IdCanal.estavel(c.guiaId, nome, c.grupo, c.url))
        }))
    }

    /**
     * Junta os canais de várias fontes numa lista só, sem número repetido: a 1ª fonte fica com os seus números;
     * as seguintes, se baterem, vão para depois do maior número usado (o usuário vê "Canal 1001" em vez de dois "1").
     * O id ganha o prefixo da fonte, para o mesmo canal em duas contas não se misturar.
     */
    fun juntar(porFonte: List<Pair<FonteTv, List<Canal>>>): List<Canal> {
        val usados = HashSet<Int>()
        // O maior número já usado, guardado à parte. Antes cada número repetido percorria o conjunto inteiro
        // (usados.maxOrNull()): com duas contas de 20 mil canais eram ~400 milhões de passos. Agora é uma conta só.
        var maior = Int.MIN_VALUE
        val saida = ArrayList<Canal>()
        for ((fonte, canais) in porFonte) {
            for (c in canais) {
                var n = c.numero
                // "n in usados" garante que já há um maior de verdade. No teto do Int (lista com número 2147483647)
                // o +1 virava negativo e o canal ia para o topo: procura o primeiro livre abaixo.
                if (n in usados) n = if (maior < Int.MAX_VALUE) maior + 1 else generateSequence(1) { it + 1 }.first { it !in usados }
                usados += n
                if (n > maior) maior = n
                saida += c.copy(id = "${fonte.id}:${c.id}", numero = n)
            }
        }
        return saida.sortedBy { it.numero }
    }

    /** O canal com aquele número, ou null. */
    fun porNumero(canais: List<Canal>, numero: Int): Canal? = canais.firstOrNull { it.numero == numero }

    /** Próximo/anterior na lista, dando a volta no fim. */
    fun vizinho(canais: List<Canal>, atual: Canal?, passo: Int): Canal? {
        if (canais.isEmpty()) return null
        val i = canais.indexOfFirst { it.id == atual?.id }.coerceAtLeast(0)
        return canais[Math.floorMod(i + passo, canais.size)]
    }
}
