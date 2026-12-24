package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.PlayerFiltro
import org.json.JSONArray
import org.json.JSONObject

/**
 * Controle parental da TV ao vivo (07/11/2026, pedido do dono): canais (ou categorias inteiras) escolhidos ficam
 * bloqueados. Bloqueado = some da lista, da grade, do ▲▼, da busca e do número digitado, e não toca, até alguém digitar
 * o PIN do painel no player (Filtros > "Mostrar categorias ocultas e canais bloqueados"). Ligar, editar e desligar também pedem o PIN
 * (nas Configurações do launcher, aba "Controle parental").
 *
 * Fica em arquivo (files/player/parental.json), e não em preferência, pelo mesmo motivo do resto do player: quem grava é o
 * processo do launcher (Configurações) e quem lê é o do player (":player"); preferência ficaria velha no outro processo.
 * Guarda só ids de canal e nomes de categoria: nada de endereço, usuário ou senha.
 *
 * Desde 10/11/2026 é a regra ÚNICA das três telas (TV ao vivo, Filmes e Séries), com o modo infantil (ver Regras).
 *
 * Só lógica pura (sem Android), testada em ControleParentalTest. Quem lê e grava o arquivo é o PlayerArmazem
 * (parental / definirParental).
 */
object ControleParental {
    const val MAX_CANAIS = 5000
    const val MAX_GRUPOS = 500

    data class Regras(
        val ligado: Boolean = false,
        val canais: Set<String> = emptySet(),   // ids de canal (Canal.id, já com o id da conta na frente)
        val grupos: Set<String> = emptySet(),   // categorias inteiras (Canal.grupo, sem espaço nas pontas)
        // Modo infantil (10/11/2026): ligado, só as categorias marcadas como infantis aparecem, nas TRÊS telas (TV ao vivo,
        // Filmes e Séries); todo o resto fica como "bloqueado" e só aparece com o PIN. Independe do `ligado` acima: dá para
        // usar só um dos dois. Os nomes valem para os três catálogos (uma categoria "Infantil" marcada vale onde existir).
        val infantil: Boolean = false,
        val infantis: Set<String> = emptySet(),
        // Ideia 91 (14/11/2026): idade máxima no modo infantil (Classificacao): filmes e séries com classificação até ela
        // aparecem de qualquer categoria. Classificacao.DESLIGADA = só as categorias infantis, como antes.
        val idadeMax: Int = Classificacao.DESLIGADA,
    ) {
        val vazio: Boolean get() = canais.isEmpty() && grupos.isEmpty()
        /** Há algo bloqueado valendo agora? (modo infantil ligado sempre bloqueia algo: tudo que não for infantil) */
        val ativo: Boolean get() = (ligado && !vazio) || infantil
    }

    /**
     * A regra ÚNICA da categoria, usada pela TV ao vivo (via [bloqueado]) e por Filmes e Séries (VodFiltro): a categoria
     * está bloqueada no controle parental, ou o modo infantil está ligado e ela não é infantil.
     */
    fun grupoBloqueado(grupo: String, r: Regras): Boolean {
        val g = grupo.trim()
        return (r.ligado && g in r.grupos) || (r.infantil && g !in r.infantis)
    }

    /** O canal está bloqueado por estas regras? (Desligado = nada bloqueado, mesmo com a lista preenchida.) */
    fun bloqueado(c: Canal, r: Regras): Boolean = (r.ligado && c.id in r.canais) || grupoBloqueado(c.grupo, r)

    /**
     * Marca ou desmarca uma categoria como infantil. Categoria adulta (PlayerFiltro.ehAdulto) nunca vira infantil: seria um
     * jeito fácil de errar o OK e deixar conteúdo adulto livre no modo das crianças.
     */
    fun alternarInfantil(r: Regras, grupo: String): Regras {
        val g = grupo.trim()
        return if (g in r.infantis) r.copy(infantis = r.infantis - g)
        else if (g.isEmpty() || PlayerFiltro.ehAdulto(g) || r.infantis.size >= MAX_GRUPOS) r
        else r.copy(infantis = r.infantis + g)
    }

    fun alternarCanal(r: Regras, id: String): Regras =
        if (id in r.canais) r.copy(canais = r.canais - id)
        else if (r.canais.size >= MAX_CANAIS) r
        else r.copy(canais = r.canais + id)

    fun alternarGrupo(r: Regras, grupo: String): Regras {
        val g = grupo.trim()
        return if (g in r.grupos) r.copy(grupos = r.grupos - g)
        else if (r.grupos.size >= MAX_GRUPOS) r
        else r.copy(grupos = r.grupos + g)
    }

    /** O item [valor] está marcado hoje? [tipo]: "grupo", "canal" ou "infantil"; outro = null. */
    fun marcado(r: Regras, tipo: String, valor: String): Boolean? = when (tipo) {
        "grupo" -> valor.trim() in r.grupos
        "canal" -> valor in r.canais
        "infantil" -> valor.trim() in r.infantis
        else -> null
    }

    /**
     * O pedido do painel web. [querMarcado] = como a pessoa quer que fique: com a lista do navegador atrasada (a TV ou outro
     * celular mudou antes) ou com dois toques seguidos, só inverter LIBERAVA o canal que a pessoa mandou bloquear.
     * null (página antiga ainda aberta) = inverte, como o OK na TV.
     */
    fun pedir(r: Regras, tipo: String, valor: String, querMarcado: Boolean?): Regras = when {
        querMarcado != null && querMarcado == marcado(r, tipo, valor) -> r
        tipo == "grupo" -> alternarGrupo(r, valor)
        tipo == "canal" -> alternarCanal(r, valor)
        tipo == "infantil" -> alternarInfantil(r, valor)
        else -> r
    }

    fun paraJson(r: Regras): String = JSONObject()
        .put("ligado", r.ligado)
        .put("canais", JSONArray(r.canais.take(MAX_CANAIS)))
        .put("grupos", JSONArray(r.grupos.take(MAX_GRUPOS)))
        .put("infantil", r.infantil)
        .put("infantis", JSONArray(r.infantis.take(MAX_GRUPOS)))
        .put("idade", r.idadeMax)
        .toString()

    /**
     * Regra de quem NÃO consegue ler o arquivo que existe (corrompido, pendrive tirado no meio da leitura, erro de E/S):
     * proteção ligada e modo infantil ligado, sem nenhuma categoria liberada, até alguém abrir o PIN. Antes (14/12/2026)
     * qualquer falha de leitura virava `Regras()` desligadas e o controle parental sumia em silêncio.
     */
    val FALHA_FECHADA = Regras(ligado = true, infantil = true)

    /** JSON válido como objeto, ou null. Texto vazio, truncado ou fora do formato é inválido. */
    fun deJsonOuNull(texto: String?): Regras? {
        if (texto.isNullOrBlank()) return null
        if (runCatching { JSONObject(texto) }.isFailure) return null
        return deJson(texto)
    }

    /**
     * Decide as regras a partir do que o disco respondeu. Arquivo que NÃO existe = nunca configurado = tudo desligado
     * (o padrão). Arquivo que existe e não lê = nunca vale "desligado": mantém a última regra boa que este processo viu,
     * e sem ela [FALHA_FECHADA]. [lida] diz se a leitura aconteceu; [texto] é o conteúdo.
     */
    fun resolver(existe: Boolean, lida: Boolean, texto: String?, ultimaBoa: Regras?): Regras {
        if (!existe) return Regras()
        if (lida) deJsonOuNull(texto)?.let { return it }
        return ultimaBoa ?: FALHA_FECHADA
    }

    fun deJson(texto: String?): Regras {
        val o = runCatching { JSONObject(texto ?: return Regras()) }.getOrNull() ?: return Regras()
        fun conjunto(chave: String, max: Int): Set<String> {
            val a = o.optJSONArray(chave) ?: return emptySet()
            val s = LinkedHashSet<String>()
            for (i in 0 until minOf(a.length(), max)) a.optText(i, "").takeIf { it.isNotEmpty() && it.length <= 2000 }?.let { s += it }
            return s
        }
        // Adulta marcada como infantil (arquivo mexido à mão ou de versão velha) não vale: some na leitura.
        val infantis = conjunto("infantis", MAX_GRUPOS).filterTo(LinkedHashSet()) { !PlayerFiltro.ehAdulto(it) }
        return Regras(o.optBoolean("ligado", false), conjunto("canais", MAX_CANAIS), conjunto("grupos", MAX_GRUPOS),
            o.optBoolean("infantil", false), infantis,
            o.optInt("idade", Classificacao.DESLIGADA).takeIf { it in Classificacao.OPCOES } ?: Classificacao.DESLIGADA)
    }
}
