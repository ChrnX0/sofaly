package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.family.ControleParental

/**
 * Player universal, busca e filtros (06/11/2026). Só lógica pura (sem Android), testada em PlayerFiltroTest.
 *
 * As listas de IPTV não trazem qualidade nem país em campo próprio: vêm no NOME, por convenção ("BR: Globo FHD",
 * "[PT] RTP 1 HD", "ESPN 4K"). Por isso tudo aqui é leitura de nome. Canal sem marca fica como "desconhecida" e só
 * some quando o usuário escolhe uma qualidade específica.
 */
object PlayerFiltro {
    enum class Qualidade { SD, HD, FHD, UHD }

    /** Filtro em vigor. `ocultas` = nomes de grupo escondidos; `mostrarOcultas` só fica true depois do PIN. */
    data class Filtro(
        val qualidade: Qualidade? = null,   // null = qualquer
        val pais: String? = null,           // null = qualquer
        val ocultas: Set<String> = emptySet(),
        val mostrarOcultas: Boolean = false,
        val parental: ControleParental.Regras = ControleParental.Regras(),   // canais bloqueados: o mesmo PIN mostra
    ) {
        val ativo: Boolean get() = qualidade != null || pais != null
    }

    // Palavras soltas (\b) para "HD" não casar com "HDTV Esportes" de outro jeito, e "4K" não casar dentro de "S4K".
    private val reUhd = Regex("""\b(4K|UHD|2160P?)\b""", RegexOption.IGNORE_CASE)
    private val reFhd = Regex("""\b(FHD|FULL ?HD|1080[PI]?)\b""", RegexOption.IGNORE_CASE)
    private val reHd = Regex("""\b(HD|HDTV|720P?)\b""", RegexOption.IGNORE_CASE)
    private val reSd = Regex("""\b(SD|480P?|576P?)\b""", RegexOption.IGNORE_CASE)

    /** Qualidade pelo nome do canal; null = o nome não diz. A mais alta que aparecer vence ("FHD/HD" = FHD). */
    fun qualidade(nome: String): Qualidade? = when {
        reUhd.containsMatchIn(nome) -> Qualidade.UHD
        reFhd.containsMatchIn(nome) -> Qualidade.FHD
        reHd.containsMatchIn(nome) -> Qualidade.HD
        reSd.containsMatchIn(nome) -> Qualidade.SD
        else -> null
    }

    // "BR: x", "BR | x", "BR - x", "[BR] x", "(BR) x", "|BR| x": 2 ou 3 letras maiúsculas no começo.
    private val rePais = Regex("""^\s*[\[(|]?\s*([A-Z]{2,3})\s*(?:[\])|]\s*[:|\-]?|[:|]|\s-\s)\s*\S""")
    // Siglas que aparecem no começo do nome e não são país.
    private val naoPais = setOf("HD", "SD", "FHD", "UHD", "TV", "VIP", "PPV", "VOD", "EPG", "NEW", "XXX", "LIVE", "24H", "ESPN", "HBO", "FOX")

    /** País/idioma pelo prefixo do nome do canal, senão pelo do grupo. null = sem prefixo. */
    fun pais(c: Canal): String? = prefixo(c.nome) ?: prefixo(c.grupo)

    private fun prefixo(s: String): String? = rePais.find(s)?.groupValues?.get(1)?.takeIf { it !in naoPais }

    /** Países presentes, do mais comum ao menos. Menos de 2 países = o filtro não serve para nada (a tela nem mostra). */
    fun paises(canais: List<Canal>): List<Pair<String, Int>> =
        canais.mapNotNull { pais(it) }.groupingBy { it }.eachCount().entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }

    /** Qualidades presentes (só as que existem viram opção), da melhor para a pior. */
    fun qualidades(canais: List<Canal>): List<Pair<Qualidade, Int>> =
        canais.mapNotNull { qualidade(it.nome) }.groupingBy { it }.eachCount().entries
            .sortedByDescending { it.key.ordinal }.map { it.key to it.value }

    // ---------------------------------------------------------------- categorias ocultas

    // Caça r27 (03/12/2026): também os nomes comuns em outras línguas. "Erótica", "Erotik", "Érotique" (er[oó]ti + c/k/q),
    // "Für Erwachsene", "Volwassenen", "Dla dorosłych", "Yetişkin", "Для взрослых", "Эротика", "Порно", "للكبار"/"للبالغين".
    private val reAdulto = Regex("""(adult|xxx|\+ ?18|18 ?\+|porn|[eé]r[oó]ti[ckq]|hot ?club|sexy|erwachsen|volwassen|doros[lł]|yeti[sş]kin|""" +
        """взросл|эрот|порн|للكبار|للبالغين)""", RegexOption.IGNORE_CASE)

    /** Grupo de conteúdo adulto pelo nome: começa oculto, sem o usuário ter de achar e esconder. */
    fun ehAdulto(grupo: String): Boolean = reAdulto.containsMatchIn(grupo)

    /** O que se soma ao nome da categoria de um item que o servidor marca como adulto ([grupoDoServidor]). */
    const val MARCA_ADULTO = "+18"

    /**
     * A categoria de um item de conta Xtream. O servidor marca o conteúdo adulto em cada item ("is_adult": "1" ou 1), e a
     * categoria pode ter um nome neutro ("VIP 3", "Premium"): sem isso ela aparecia sem PIN, na busca e até como infantil.
     * Item marcado numa categoria que o nome não denuncia vai para "<categoria> +18", que [ehAdulto] reconhece: some por
     * padrão, nunca vira infantil e fica de fora da classificação por idade, como as outras adultas (caça r27, 03/12/2026).
     */
    fun grupoDoServidor(grupo: String, isAdult: Any?): String {
        val t = isAdult?.toString()?.trim()?.lowercase().orEmpty()
        val marcado = t == "true" || t.toDoubleOrNull() == 1.0
        return if (!marcado || ehAdulto(grupo)) grupo else if (grupo.isBlank()) MARCA_ADULTO else "${grupo.trim()} $MARCA_ADULTO"
    }

    /** Ocultas de fato = as que o usuário escondeu + as adultas, menos as adultas que ele liberou (com PIN). */
    fun ocultasEfetivas(canais: List<Canal>, escondidas: Set<String>, liberadas: Set<String>): Set<String> {
        val adultas = canais.asSequence().map { it.grupo.trim() }.filter { it.isNotEmpty() && ehAdulto(it) }.toSet()
        return escondidas + (adultas - liberadas)
    }

    /**
     * Aplica o filtro. Grupo oculto e canal bloqueado pelo controle parental somem de tudo (lista, ▲▼ e número digitado)
     * até o PIN mostrar.
     */
    fun aplicar(canais: List<Canal>, f: Filtro): List<Canal> {
        if (!f.ativo && (f.mostrarOcultas || (f.ocultas.isEmpty() && !f.parental.ativo))) return canais
        return canais.filter { c ->
            (f.mostrarOcultas || (c.grupo.trim() !in f.ocultas && !ControleParental.bloqueado(c, f.parental))) &&
                (f.qualidade == null || qualidade(c.nome) == f.qualidade) &&
                (f.pais == null || pais(c) == f.pais)
        }
    }

    /**
     * O canal pode aparecer no "Continuar" da HOME (ultimo.json)? Não se estiver bloqueado pelo controle parental nem se
     * for de categoria oculta (as adultas inclusive). Mesmo com o PIN digitado no player: a HOME é a tela de todo mundo,
     * e o PIN só vale dentro do player.
     */
    fun podeIrParaHome(c: Canal, ocultas: Set<String>, parental: ControleParental.Regras): Boolean =
        !ControleParental.bloqueado(c, parental) && c.grupo.trim() !in ocultas

    /**
     * Na hora de MOSTRAR o "Continuar" (lote 10/11/2026): o ultimo.json foi gravado quando o canal podia, mas o controle
     * parental ou o modo infantil pode ter sido ligado depois. [canal] = o canal de id [id] achado na lista guardada
     * (null = não achei). Sem o canal não dá para saber a categoria: com o parental valendo, na dúvida não mostra.
     */
    fun ultimoPodeAparecer(id: String, canal: Canal?, ocultas: Set<String>, parental: ControleParental.Regras): Boolean = when {
        parental.ligado && id in parental.canais -> false
        canal == null -> !parental.ativo
        else -> podeIrParaHome(canal, ocultas, parental)
    }

    // ---------------------------------------------------------------- busca

    /** A chave de busca de um nome: minúsculas, sem acento, em qualquer escrita. A regra está em [NameFold.fold]. */
    fun normalizar(s: String): String = NameFold.fold(s)

    /**
     * Chave de "é o mesmo nome?" (juntar séries M3U, juntar o mesmo programa em vários canais): o [normalizar] sem os
     * espaços, ou, num nome sem nenhuma letra nem número ("★★★", "🎬"), o próprio texto sem espaços e em minúscula, para
     * dois nomes só de símbolo diferentes não virarem a mesma chave vazia. Texto latino com letra: a mesma de antes.
     */
    fun sameNameKey(s: String): String =
        normalizar(s).replace(" ", "").ifEmpty { s.filterNot { it.isWhitespace() }.lowercase() }

    /**
     * Quantos caracteres a [palavra] (já normalizada) precisa ter para casar no MEIO de uma palavra do nome. Latino e
     * escritas com espaço: 4, para "sic" não achar "music box". Escrita sem espaço (CJK, tailandês...) põe o nome todo
     * numa palavra só, então o pedaço procurado pode estar no meio ("新闻" em "中央电视台新闻"): ideograma, kana e hangul
     * (cada caractere é uma sílaba ou uma palavra) pedem 2, senão um ideograma comum como "台" (estação) casaria com quase
     * todo canal chinês (revisão de 03/12/2026); tailandês, laosiano, khmer, birmanês e tibetano são letra por letra e
     * pedem os mesmos 4 do latino. Conta em code points (ideograma raro fora do BMP é um só).
     */
    fun insideMatchMinLength(palavra: String): Int {
        var i = 0
        while (i < palavra.length) {
            val cp = palavra.codePointAt(i); i += Character.charCount(cp)
            if ((cp >= 0x2E80 || cp in 0x1100..0x11FF) && Character.UnicodeScript.of(cp) in SILABICAS) return 2
        }
        return 4
    }

    /**
     * Escritas em que trocar, tirar ou pôr UMA letra é erro de digitação/voz: os alfabetos latino, cirílico, grego, armênio
     * e georgiano (e os dígitos 0-9). Ideograma, kana e hangul (cada caractere é sílaba ou palavra: "湖南卫视" x "湖北卫视"
     * são canais diferentes), abugidas (tailandês, devanágari...) e abjads (árabe, hebraico: a palavra é um esqueleto curto
     * de consoantes) ficam de fora: lá a busca tolerante (CanalBusca, BuscaUnica) exige o
     * nome certo (revisão de 03/12/2026). [ch] já normalizado ([normalizar]).
     */
    fun allowsTypo(ch: Char): Boolean =
        ch in 'a'..'z' || ch in '0'..'9' || (ch >= '\u0080' && !ch.isSurrogate() && Character.UnicodeScript.of(ch.code) in ALFABETOS)

    /** Toda letra de [palavra] admite erro de digitação ([allowsTypo]). */
    fun allowsTypos(palavra: String): Boolean = palavra.all { allowsTypo(it) }

    private val ALFABETOS = java.util.EnumSet.of(
        Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK,
        Character.UnicodeScript.ARMENIAN, Character.UnicodeScript.GEORGIAN,
    )

    private val SILABICAS = java.util.EnumSet.of(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL, Character.UnicodeScript.BOPOMOFO,
    )

    /**
     * Busca por nome do canal e pelo programa que está passando (`programa` devolve o título de agora, ou null).
     * Todas as palavras do termo precisam aparecer. Ordem: nome que começa com o termo, nome que contém, depois
     * quem só bateu pelo programa. Número digitado busca também o número do canal.
     */
    fun buscar(canais: List<Canal>, termo: String, programa: (Canal) -> String? = { null }, max: Int = 500): List<Canal> {
        val t = normalizar(termo)
        if (t.isEmpty()) return emptyList()
        val palavras = t.split(' ')
        val comeca = ArrayList<Canal>(); val contem = ArrayList<Canal>(); val peloPrograma = ArrayList<Canal>()
        for (c in canais) {
            val n = normalizar(c.nome)
            when {
                n.startsWith(t) || c.numero.toString() == t -> comeca += c
                palavras.all { n.contains(it) } -> contem += c
                else -> programa(c)?.let { p -> val np = normalizar(p); if (palavras.all { np.contains(it) }) peloPrograma += c }
            }
            if (comeca.size >= max) break
        }
        return (comeca + contem + peloPrograma).take(max)
    }

    /** Resumo curto do filtro para o título da coluna ("4K · BR"); vazio = nenhum. */
    fun resumo(f: Filtro): String = listOfNotNull(f.qualidade?.let { rotulo(it) }, f.pais).joinToString(" · ")

    fun rotulo(q: Qualidade): String = when (q) { Qualidade.UHD -> "4K"; Qualidade.FHD -> "Full HD"; Qualidade.HD -> "HD"; Qualidade.SD -> "SD" }
}
