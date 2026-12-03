package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.search.BuscaUnica
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.util.Locale

/**
 * Busca nos ajustes (elevação 12.2, onda 1, 17/11/2026): a regra, pura (BuscaAjustesTest). A tela é a das
 * Configurações (ConfigLauncherActivity), que monta o índice com as linhas de verdade de cada aba, no idioma da TV.
 *
 * Por nome: o título e a explicação de cada linha, na língua da TV (as traduções já são o texto da linha). A palavra
 * procurada tem de começar uma palavra da linha ("ler" não acha "Alertas"; 03/12/2026), em qualquer escrita ([normalizar]);
 * em japonês, chinês e tailandês, que não separam palavras com espaço, vale um pedaço do meio ([comecaPalavra]).
 * Por palavra extra: a linha pode levar palavras que não aparecem na tela ([Entrada.palavras]; a tabela é da tela das
 * Configurações, recursos elv_aj_kw_*): "simples" acha "Tela fácil", "placar" o jogo do seu time, "Netflix" os botões.
 * Por sinônimo: cada língua tem grupos de palavras que querem dizer a mesma coisa para quem procura (recurso
 * elv_aj_sinonimos: grupos separados por ";", palavras por ","). "fonte" acha "Tamanho do texto" porque "fonte",
 * "letra" e "texto" estão no mesmo grupo. A palavra procurada vale se ELA ou um sinônimo dela estiver na linha.
 *
 * "Mexidos há pouco": as últimas [MAX_RECENTES] linhas em que a pessoa deu OK, a mais recente primeiro.
 */
object BuscaAjustes {
    const val MAX_RECENTES = 8
    const val MAX_RESULTADOS = 12

    /**
     * [extras]: linha da tela Extras (ExtrasActivity, outra tela): o resultado abre o Extras com o foco nela.
     * [palavras]: palavras extras da linha para a busca, que não aparecem na tela (ex.: "simples" na "Tela fácil").
     */
    data class Entrada(val aba: Int, val titulo: String, val detalhe: String, val extras: Boolean = false, val palavras: String = "")
    data class Recente(val aba: Int, val titulo: String, val em: Long)

    /**
     * Minúsculas, sem acento e só letras/números de QUALQUER escrita separados por um espaço (revisão de 03/12/2026: a
     * do player, PlayerFiltro.normalizar, só guarda a-z e 0-9, e em ar/el/hi/ja/ko/ru/th/uk/zh o termo virava vazio e a
     * busca dos ajustes não achava nada). Os sinais que se combinam (acento latino, harakat árabe, dakuten japonês, tons
     * do tailandês) saem dos dois lados, então "ΚΟΥΜΠΙΑ" acha "Κουμπιά" e "التَّحَكُّم" acha "التحكم". Os sinais de vogal
     * que ocupam espaço (devanágari) ficam: são parte da palavra. Com a-z e 0-9 dá o mesmo que a do player.
     */
    fun normalizar(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(SINAIS, "").lowercase(Locale.ROOT).replace(NAO_LETRA, " ").trim()

    private val SINAIS = Regex("""\p{Mn}+""")
    private val NAO_LETRA = Regex("""[^\p{L}\p{M}\p{Nd}]+""")

    /** As palavras de [termo], normalizadas ([normalizar]). */
    fun palavras(termo: String): List<String> = normalizar(termo).split(' ').filter { it.isNotEmpty() }

    /** Escritas que não separam palavras com espaço (ja, zh, th...): nelas um pedaço do meio da frase vale. */
    private fun semEspaco(c: Char): Boolean = when (Character.UnicodeScript.of(c.code)) {
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.THAI, Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER,
        Character.UnicodeScript.MYANMAR -> true
        else -> false
    }

    /** "letra,fonte,texto;wifi,rede,internet" -> grupos normalizados. */
    fun grupos(recurso: String): List<Set<String>> = recurso.split(';').map { g ->
        g.split(',').map { normalizar(it) }.filter { it.isNotEmpty() }.toSet()
    }.filter { it.size > 1 }

    /** A palavra e seus sinônimos (a própria primeiro). */
    fun expandir(palavra: String, grupos: List<Set<String>>): Set<String> =
        setOf(palavra) + grupos.filter { g -> palavra in g || g.any { it.length >= 4 && palavra.length >= 4 && it.startsWith(palavra) } }.flatten()

    /**
     * [p] começa alguma palavra de [texto] (os dois já normalizados)? Só no começo da palavra, nunca no meio: "ler" acha
     * "Ler em voz alta", não "aLERtas" (Sala, 03/12/2026). [p] pode ter espaço ("tela de descanso"): vale igual.
     * Em escrita sem espaço entre palavras ([semEspaco]: japonês, chinês, tailandês) vale em qualquer lugar: "ボタン" acha
     * "リモコンのボタン" e "按钮" acha "遥控器按钮"; e logo depois de uma letra dessas também é começo ("テレビtv": "tv").
     */
    fun comecaPalavra(texto: String, p: String): Boolean {
        if (p.isEmpty()) return false
        val qualquerLugar = semEspaco(p[0])
        var i = texto.indexOf(p)
        while (i >= 0) {
            if (i == 0 || qualquerLugar || texto[i - 1] == ' ' || semEspaco(texto[i - 1])) return true
            i = texto.indexOf(p, i + 1)
        }
        return false
    }

    /** Uma letra errada (elevação 3.11), só em palavra inteira ou no começo dela, de 4 letras ou mais. */
    private fun quaseNoComeco(texto: String, p: String): Boolean =
        p.length >= 4 && texto.split(' ').any { w -> BuscaUnica.umaLetra(p, w) || (w.length > p.length && BuscaUnica.umaLetra(p, w.take(p.length))) }

    /**
     * As linhas que batem com [termo]: cada palavra do termo (ou um sinônimo) tem de começar uma palavra do título, da
     * explicação ou das palavras extras da linha ([Entrada.palavras]). Sem acento e sem diferença de maiúscula.
     * Ordem (vale a melhor de cada palavra): título; sinônimo no título; explicação; palavra extra; sinônimo na explicação;
     * sinônimo nas palavras extras; uma letra errada no título. Empate: título curto antes.
     */
    fun procurar(entradas: List<Entrada>, termo: String, grupos: List<Set<String>>, max: Int = MAX_RESULTADOS): List<Entrada> {
        val palavras = palavras(termo)
        if (palavras.isEmpty()) return emptyList()
        val sinonimos = palavras.associateWith { expandir(it, grupos) - it }
        val vistos = HashSet<String>()
        return entradas.mapNotNull { e ->
            val t = normalizar(e.titulo)
            val d = normalizar(e.detalhe)
            val k = normalizar(e.palavras)
            var pts = 0
            for (p in palavras) {
                val sin = sinonimos.getValue(p)
                pts += when {
                    comecaPalavra(t, p) -> 0
                    sin.any { comecaPalavra(t, it) } -> 1
                    comecaPalavra(d, p) -> 2
                    comecaPalavra(k, p) -> 3
                    sin.any { comecaPalavra(d, it) } -> 4
                    sin.any { comecaPalavra(k, it) } -> 5
                    quaseNoComeco(t, p) -> 6
                    else -> return@mapNotNull null
                }
            }
            Triple(e, pts, e.titulo.length)
        }.sortedWith(compareBy({ it.second }, { it.third }))
            .filter { vistos.add("${it.first.aba}|${it.first.titulo}") }   // a mesma linha montada duas vezes aparece uma
            .take(max).map { it.first }
    }

    /** Guarda o OK na linha [titulo] da aba [aba]: vai para o topo, sem repetir, até [MAX_RECENTES]. */
    fun lembrar(lista: List<Recente>, aba: Int, titulo: String, agora: Long): List<Recente> =
        (listOf(Recente(aba, titulo, agora)) + lista.filterNot { it.aba == aba && it.titulo == titulo }).take(MAX_RECENTES)

    fun texto(l: List<Recente>): String = JSONArray().apply {
        l.forEach { put(JSONObject().put("a", it.aba).put("t", it.titulo).put("em", it.em)) }
    }.toString()

    fun ler(t: String?): List<Recente> = runCatching {
        val a = JSONArray(t ?: return emptyList())
        (0 until a.length()).map { i -> a.getJSONObject(i).let { Recente(it.getInt("a"), it.getString("t"), it.getLong("em")) } }
    }.getOrDefault(emptyList())
}
