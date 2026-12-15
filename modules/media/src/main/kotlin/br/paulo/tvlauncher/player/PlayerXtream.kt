package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.JsonEmFluxo
import br.paulo.tvlauncher.TvDeVolta
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

/**
 * Player universal, passo 1 (06/11/2026): conta "Xtream Codes", o formato que o 1-Stream e quase todo player de
 * IPTV usam (servidor + usuário + senha, em vez de um link de lista).
 *
 * Aqui só ficam a montagem dos endereços e a leitura das respostas (JSON), sem rede nem Android, para testar no
 * computador. Quem baixa é o passo 2. A senha vai no endereço porque o protocolo é assim (não há outra forma):
 * por isso esses endereços NUNCA vão para log nem para o painel.
 */
object Xtream {
    data class Conta(val servidor: String, val usuario: String, val senha: String)

    /** O que o servidor diz da conta: situação, validade e telas simultâneas. */
    data class Situacao(
        val ativa: Boolean,
        val status: String,          // "Active", "Expired", "Banned"... (o texto que o servidor mandar)
        val expiraEm: Long?,         // segundos desde 1970; null = sem validade (ou não informado)
        val telasMax: Int?,
        val telasEmUso: Int?,
        val usuario: String = "",    // o nome de usuário que o servidor confirma (área "Conta" das Configurações)
        val criadaEm: Long? = null,  // segundos desde 1970 (created_at)
        val teste: Boolean = false,  // is_trial = 1: conta de teste
        val mensagem: String = "",   // recado do vendedor, quando ele manda um
        val formatos: List<String> = emptyList(),   // allowed_output_formats ("m3u8", "ts"...); vazio = não informado
    )

    /** O login lista formatos e `ts` não está entre eles, mas `m3u8` está: o canal ao vivo tem de ser HLS. Pura. */
    fun soHls(formatos: List<String>): Boolean =
        formatos.isNotEmpty() && formatos.none { it.equals("ts", true) } && formatos.any { it.equals("m3u8", true) }

    data class Categoria(val id: String, val nome: String)

    private val ARQUIVO_DA_API = Regex("/(player_api|get)\\.php$", RegexOption.IGNORE_CASE)

    /**
     * Arruma o servidor digitado pelo usuário: põe http:// se faltar, tira "/" e "player_api.php" do fim.
     * Devolve null se não der um endereço http/https usável.
     */
    fun normalizarServidor(digitado: String): String? {
        var s = digitado.trim()
        if (s.isEmpty() || ' ' in s) return null
        if (!s.contains("://")) s = "http://$s"
        val minusculo = s.lowercase()
        if (!minusculo.startsWith("http://") && !minusculo.startsWith("https://")) return null
        // Sem diferenciar maiúscula: o endereço colado pode trazer "Player_Api.php" ou "GET.PHP"; o arquivo da API sai do endereço do servidor em qualquer caixa.
        s = s.substringBefore('?').removeSuffix("/").replace(ARQUIVO_DA_API, "").removeSuffix("/")
        // "http://" sozinho vira "http:" depois de tirar as barras: sem "://" não tem servidor nenhum
        val host = s.substringAfter("://", "").substringBefore('/').substringBefore(':')
        return if (host.isEmpty()) null else s
    }

    private fun cod(v: String) = URLEncoder.encode(v, "UTF-8")   // senha com &, # ou espaço não quebra o endereço

    /** Endereço da API. Sem `acao` = login (devolve user_info). */
    fun urlApi(conta: Conta, acao: String? = null, extra: Map<String, String> = emptyMap()): String {
        val b = StringBuilder("${conta.servidor}/player_api.php?username=${cod(conta.usuario)}&password=${cod(conta.senha)}")
        if (acao != null) b.append("&action=").append(cod(acao))
        extra.forEach { (k, v) -> b.append('&').append(cod(k)).append('=').append(cod(v)) }
        return b.toString()
    }

    fun urlCategoriasAoVivo(conta: Conta) = urlApi(conta, "get_live_categories")
    fun urlCanaisAoVivo(conta: Conta) = urlApi(conta, "get_live_streams")
    fun urlGuiaCurto(conta: Conta, streamId: String, quantos: Int = 4) =
        urlApi(conta, "get_short_epg", mapOf("stream_id" to streamId, "limit" to quantos.toString()))
    /** Guia completo de todos os canais, no formato XMLTV (lido pelo Xmltv.kt). */
    fun urlGuiaXmltv(conta: Conta) = "${conta.servidor}/xmltv.php?username=${cod(conta.usuario)}&password=${cod(conta.senha)}"

    /**
     * Endereço do vídeo de um canal. "ts" é o padrão do protocolo; "m3u8" (HLS) quando o servidor permitir, porque
     * o Media3 se recupera melhor de queda de rede com HLS.
     */
    fun urlCanal(conta: Conta, streamId: String, formato: String = "ts"): String = urlCanal(prefixoCanal(conta), streamId, formato)

    /**
     * O começo do endereço de canal ("<servidor>/live/<usuário>/<senha>/"), igual para todos os canais da conta. Quem monta
     * milhares de endereços (a lista guardada, PlayerDados.canaisDeGuardados) faz este uma vez só: antes eram 3
     * URLEncoder por canal, 2 deles sempre com o mesmo usuário e senha (15/12/2026).
     */
    fun prefixoCanal(conta: Conta): String = "${conta.servidor}/live/${cod(conta.usuario)}/${cod(conta.senha)}/"

    fun urlCanal(prefixo: String, streamId: String, formato: String = "ts"): String =
        "$prefixo${codId(streamId)}.${if (formato == "m3u8") "m3u8" else "ts"}"

    /** O stream_id quase sempre é só número: o URLEncoder o devolveria igual, então nem passa por ele. */
    private fun codId(v: String): String {
        for (ch in v) if (ch !in 'a'..'z' && ch !in 'A'..'Z' && ch !in '0'..'9' && ch != '.' && ch != '-' && ch != '_' && ch != '*') return cod(v)
        return v
    }

    /** Por que um canal não abre, segundo a própria conta (18/11/2026: "usar tudo o que a lista dá a nosso favor"). */
    enum class Motivo { VENCIDA, INATIVA, TELAS_CHEIAS }

    /**
     * Depois de o canal falhar: a conta explica? Vencida (exp_date no passado), recusada pelo servidor (status), ou todas
     * as telas do plano em uso (active_cons >= max_connections: outro aparelho está com a lista aberta). null = a conta
     * está em ordem, o problema é o canal ou a rede. [agoraS] em segundos.
     */
    fun motivoSemSinal(s: Situacao?, agoraS: Long): Motivo? {
        if (s == null) return null
        s.expiraEm?.let { if (it in 1 until agoraS) return Motivo.VENCIDA }
        if (!s.ativa) return Motivo.INATIVA
        val max = s.telasMax ?: return null
        val uso = s.telasEmUso ?: return null
        return if (max > 0 && uso >= max) Motivo.TELAS_CHEIAS else null
    }

    /** Lê a resposta do login. null = não é uma resposta Xtream (servidor errado, página de erro em HTML...). */
    /**
     * Data do painel em segundos desde 1970, ou null. Caça 02/12/2026 (casos extremos): há painel que manda em
     * milissegundos e há "validade infinita" com número gigante; multiplicado por 1000 na tela, ele estourava o Long e a
     * área Conta dizia "venceu há 20 mil dias". Milissegundos viram segundos; acima do ano 5000, sem validade.
     */
    fun segundosDeData(v: Long): Long? = when {
        v <= 0 -> null
        v < LIMITE_SEGUNDOS -> v
        v / 1000 < LIMITE_SEGUNDOS -> v / 1000
        else -> null
    }
    private const val LIMITE_SEGUNDOS = 95_617_584_000L   // 01/01/5000

    fun lerSituacao(json: String): Situacao? {
        val raiz = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val u = raiz.optJSONObject("user_info") ?: return null
        val status = texto(u, "status")
        // Alguns servidores mandam número como texto ("1735689600"), outros como número, outros null.
        fun numero(chave: String): Long? = when (val v = u.opt(chave)) {
            is Number -> v.toLong()
            is String -> v.trim().let { t -> t.toLongOrNull() ?: t.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong() }
            else -> null
        }
        // auth 1 = usuário e senha certos; mesmo assim a conta pode estar vencida ("Expired"), por isso olha os dois.
        val autenticou = u.optString("auth", "0").trim() == "1"
        return Situacao(
            ativa = autenticou && (status.isEmpty() || status.equals("Active", ignoreCase = true)),
            status = status,
            expiraEm = numero("exp_date")?.let(::segundosDeData),
            telasMax = numero("max_connections")?.takeIf { it >= 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
            telasEmUso = numero("active_cons")?.takeIf { it >= 0 }?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt(),
            usuario = u.optString("username", "").let { if (it == "null") "" else it.trim() }.take(80),
            criadaEm = numero("created_at")?.let(::segundosDeData),
            teste = u.optString("is_trial", "0").trim() == "1",
            mensagem = u.optString("message", "").let { if (it == "null") "" else it.trim() }.take(200),
            formatos = u.optJSONArray("allowed_output_formats")?.let { a -> (0 until a.length()).mapNotNull { if (a.isNull(it)) null else a.optString(it, "").trim().ifEmpty { null } } }.orEmpty(),
        )
    }

    /**
     * Lista M3U que na verdade é de um painel Xtream ("http://servidor/get.php?username=…&password=…", o link que os
     * vendedores costumam mandar): devolve a conta, para a área "Conta" das Configurações consultar a situação dela.
     * Qualquer outro link = null (lista comum, sem dados de conta).
     */
    fun contaDaLista(link: String): Conta? {
        val semFrag = link.trim().substringBefore('#')
        val caminho = semFrag.substringBefore('?')
        if (!caminho.lowercase().endsWith("/get.php")) return null
        val servidor = normalizarServidor(caminho) ?: return null
        val params = semFrag.substringAfter('?', "").split('&').mapNotNull { par ->
            val k = par.substringBefore('=', ""); if (k.isEmpty()) null
            else k.lowercase() to runCatching { java.net.URLDecoder.decode(par.substringAfter('='), "UTF-8") }.getOrDefault("")
        }.toMap()
        val usuario = params["username"].orEmpty(); val senha = params["password"].orEmpty()
        return if (usuario.isEmpty() || senha.isEmpty()) null else Conta(servidor, usuario, senha)
    }

    /** Texto do campo, aparado; "" se faltar ou for null (o optString do Android devolve o TEXTO "null" para um null do JSON). */
    private fun texto(o: JSONObject, campo: String): String = if (o.isNull(campo)) "" else o.optString(campo, "").trim()

    fun lerCategorias(json: String): List<Categoria> {
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.opt("category_id")?.toString()?.takeIf { it.isNotEmpty() && it != "null" } ?: return@mapNotNull null
            Categoria(id, texto(o, "category_name"))
        }
    }

    /**
     * Lê a lista de canais ao vivo e monta os Canal com o endereço de vídeo já pronto.
     * `categorias` traduz category_id -> nome do grupo (vem de lerCategorias).
     */
    fun lerCanais(json: String, conta: Conta, categorias: List<Categoria> = emptyList(), formato: String = "ts"): List<Canal> {
        val a = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        return lerCanais(objetos(a), conta, categorias, formato)
    }

    /** Os objetos de um JSONArray (o que não é objeto fica de fora). */
    fun objetos(a: JSONArray): Sequence<JSONObject> = (0 until a.length()).asSequence().mapNotNull { a.optJSONObject(it) }

    /** Igual, de um fluxo ([JsonEmFluxo]): para no máximo e não lê o resto. */
    fun lerCanais(itens: Sequence<JSONObject>, conta: Conta, categorias: List<Categoria> = emptyList(), formato: String = "ts"): List<Canal> {
        val grupos = categorias.associate { it.id to it.nome }
        val numeracao = M3u.Numeracao()
        val usados = numeracao.usados
        val canais = ArrayList<Canal>()
        for (o in itens) {
            if (canais.size >= M3u.MAX_CANAIS) break
            val sid = o.opt("stream_id")?.toString()?.takeIf { it.isNotEmpty() && it != "null" } ?: continue
            // "num" é o número que o servidor sugere; repetido ou ausente -> próximo livre
            val numero = (o.opt("num")?.toString()?.toIntOrNull())?.takeIf { it in 1..99_999 && it !in usados }
                ?: numeracao.livre(canais.size + 1)
            usados += numero
            val logo = texto(o, "stream_icon")
            canais += Canal(
                id = "x$sid",
                nome = M3u.curto(texto(o, "name")).ifEmpty { "Canal $numero" },
                numero = numero,
                grupo = PlayerFiltro.grupoDoServidor(M3u.curto(grupos[o.opt("category_id")?.toString()].orEmpty()), o.opt("is_adult")),
                logo = if (M3u.urlAceita(logo)) logo else "",
                url = urlCanal(conta, sid, formato),
                guiaId = o.optString("epg_channel_id", "").let { if (it == "null") "" else it.trim() }.takeIf { it.length <= M3u.MAX_NOME }.orEmpty(),
                // TV de volta: tv_archive = 1 e tv_archive_duration = dias guardados
                arquivoDias = if (o.optString("tv_archive", "0").trim() == "1") TvDeVolta.dias(o.opt("tv_archive_duration")).coerceAtLeast(1) else 0,
                // Quando o canal entrou na lista (vem como texto ou número): alimenta a categoria "Novos".
                adicionado = o.opt("added")?.toString()?.trim()?.toLongOrNull()?.takeIf { it in 1..4_102_444_800L } ?: 0L,
            )
        }
        // Um epg_channel_id repetido em canais sem relação (as maratonas "24 Horas" com o id da TV Cultura) sai aqui.
        return SharedGuideId.clean(canais)
    }
}
