package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.family.ControleParental
import java.text.Normalizer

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

    /**
     * Minúsculas, sem acento e só letras/números separados por um espaço: "Esporte Interativo HD" ~ "esporte inter".
     *
     * Caça de 03/12/2026: antes só sobrava a-z/0-9, e nome em cirílico, árabe, grego, CJK, tailandês, hebraico ou
     * devanágari virava texto vazio (a busca não achava, e séries M3U de nomes diferentes viravam uma só). Agora:
     *  - texto latino sai EXATAMENTE como antes (teste de ouro em PlayerFilterScriptsTest): a-z/0-9 ficam; letra latina
     *    que não vira a-z ("ß", "ø", "ı") e qualquer símbolo continuam separando. Chaves já gravadas não mudam;
     *  - letras e números das outras escritas ficam, em minúscula; o sigma final vira sigma ("ς" = "σ");
     *  - acento só sai do latino, do grego e do cirílico ("Ελλάδα" = "ελλαδα", "Ё" = "е"), e as vogais/hamza do árabe e os
     *    pontos do hebraico ("أحمد" = "احمد", "שָׁלוֹם" = "שלום"), como se digita na busca. Marca de tailandês,
     *    devanágari, kana etc. é parte da letra e fica ("ช่อง", "हिन्दी", "ガ"); a saída volta composta (NFC);
     *  - latino colado em outra escrita vira duas palavras ("CCTV5体育" = "cctv5 体育"): as palavras latinas saem as
     *    mesmas de antes, e as regras por palavra latina (esporte, país, número) seguem valendo;
     *  - largura cheia/meia vira a normal ("ＣＣＴＶ１" = "cctv1", antes sumia); dígito de outra escrita vira 0-9 e se
     *    comporta como o ASCII ("MBC٢" = "MBC2" = "mbc2", "شبكه۳" = "شبكه3" = "شبكه 3");
     *    o tatweel árabe (alongamento, "ـ") e o ZWNJ/ZWJ (U+200C/U+200D, que só mudam a forma da letra no persa, árabe e
     *    índicas) somem sem separar dentro de palavra de outra escrita ("می‌خواهم" = "میخواهم"); no latino separam, como antes;
     *  - as variantes de letra do árabe/persa/urdu viram a forma árabe ("شبکه" = "شبكه", "ایران" = "ايران", "قناة" = "قناه",
     *    "مصری" = "مصرى"): ver [arabicLetter]. Hebraico e as outras escritas não mudam.
     * Pedaço no meio de nome em escrita sem espaço (CJK, tailandês...): ver [insideMatchMinLength].
     */
    fun normalizar(s: String): String {
        if (s.all { it < '\u0080' }) return normalizarAscii(s)
        val d = Normalizer.normalize(foldWidth(s), Normalizer.Form.NFD)
        val out = StringBuilder(d.length)
        var ultimo = NADA          // o que foi a última letra posta: NADA (ou separador), LATINO ou OUTRA escrita
        var marcasFicam = false    // a letra de antes é de uma escrita cujas marcas fazem parte dela (não latino/grego/cirílico)
        var semEspaco = false      // a letra de antes é de escrita sem espaço (CJK, tailandês...)
        var separar = false        // separador pendente: vira um espaço só se vier outra letra
        var ascii = true
        fun por(cp: Int, tipo: Int) {
            if (out.isNotEmpty() && (separar || (ultimo != NADA && ultimo != tipo))) out.append(' ')
            separar = false
            out.appendCodePoint(cp)
            if (cp >= 0x80) ascii = false
            ultimo = tipo
        }
        var i = 0
        while (i < d.length) {
            val cp = d.codePointAt(i); i += Character.charCount(cp)
            val tipo = Character.getType(cp)
            if (tipo == Character.NON_SPACING_MARK.toInt() || tipo == Character.COMBINING_SPACING_MARK.toInt() ||
                tipo == Character.ENCLOSING_MARK.toInt()) {
                when {
                    ehSeletorDeVariante(cp) -> {}                                      // emoji/ideograma: só aparência
                    marcasFicam -> { out.appendCodePoint(cp); ascii = false }           // parte da letra de antes
                    tipo == Character.NON_SPACING_MARK.toInt() -> {}                   // acento: some, como sempre
                    else -> { separar = true; marcasFicam = false; semEspaco = false }  // como antes: separa
                }
                continue
            }
            val lc = Character.toLowerCase(cp)
            if (lc in 'a'.code..'z'.code || lc in '0'.code..'9'.code) {
                por(lc, LATINO); marcasFicam = false; semEspaco = false; continue
            }
            if (cp < 0x80) { separar = true; marcasFicam = false; semEspaco = false; continue }
            val escrita = Character.UnicodeScript.of(cp)
            when {
                (cp == TATWEEL || cp == ZWNJ || cp == ZWJ) && ultimo == OUTRA && !separar -> {}
                escrita == Character.UnicodeScript.LATIN || escrita == Character.UnicodeScript.COMMON ||
                    escrita == Character.UnicodeScript.INHERITED || escrita == Character.UnicodeScript.UNKNOWN -> {
                    // A marca de som longo do japonês ("ー", comum a várias escritas) é parte da palavra em kana.
                    if (tipo == Character.MODIFIER_LETTER.toInt() && semEspaco && ultimo == OUTRA && !separar) {
                        out.appendCodePoint(cp); ascii = false
                    } else { separar = true; marcasFicam = false; semEspaco = false }
                }
                // Dígito de outra escrita: vira 0-9 e daí em diante é o dígito ASCII (mesma marca de latino), para
                // "شبکه۳" sair como "شبکه3" ("شبکه 3") e "MBC٢" como "MBC2" ("mbc2"); antes colava/separava ao contrário.
                Character.isDigit(cp) -> { por('0'.code + Character.digit(cp, 10), LATINO); marcasFicam = false; semEspaco = false }
                Character.isLetter(cp) || tipo == Character.LETTER_NUMBER.toInt() -> {
                    val l = when {
                        escrita == Character.UnicodeScript.ARABIC -> arabicLetter(cp, proximaNaoMarca(d, i))
                        lc == SIGMA_FINAL -> SIGMA
                        else -> lc
                    }
                    por(l, OUTRA)
                    marcasFicam = escrita !in MARCAS_SAEM
                    semEspaco = escrita in SEM_ESPACO
                }
                else -> { separar = true; marcasFicam = false; semEspaco = false }
            }
        }
        val r = out.toString()
        return if (ascii) r else Normalizer.normalize(r, Normalizer.Form.NFC)
    }

    /**
     * Variantes de grafia do árabe, do persa e do urdu viram UMA forma, a do árabe (a mesma escolha do Lucene): quem digita
     * com teclado persa escreve "ک"/"ی" onde a lista árabe tem "ك"/"ي", e "ة"/"ه", "ى"/"ي" se trocam no fim da palavra.
     * Não é erro de digitação (o árabe não tem essa tolerância, ver [allowsTypo]): sem isso "شبکه 3" não achava "شبكه 3".
     * ک→ك; ی, ى→ي; ة, ھ, ہ, ۀ→ه; ٱ (e أ إ آ, que o NFD já separa da hamza/madda)→ا. [proximo] = o code point seguinte no
     * texto em NFD: o NFD separa "ۀ" em "ە" + hamza em cima, e só essa dupla vira "ه" ("ە" sozinho é a vogal do curdo).
     */
    private fun arabicLetter(cp: Int, proximo: Int): Int = when (cp) {
        0x06A9 -> 0x0643                                     // ک kaf persa (keheh) -> ك
        0x06CC, 0x0649 -> 0x064A                             // ی yeh persa, ى alef maqsura -> ي
        0x0629, 0x06BE, 0x06C1, 0x06C0 -> 0x0647              // ة teh marbuta, ھ heh doachashmee, ہ heh goal, ۀ -> ه
        0x06D5 -> if (proximo == 0x0654) 0x0647 else cp       // ە + hamza em cima (o "ۀ" em NFD) -> ه
        0x0622, 0x0623, 0x0625, 0x0671 -> 0x0627              // آ أ إ ٱ -> ا
        else -> cp
    }

    /**
     * O primeiro code point a partir de [i] que não é sinal vocálico (Mn): no NFD a fatha (ccc 30) vem antes da hamza
     * (ccc 230), então em "خانۀَ" a hamza do "ۀ" não é o vizinho imediato. Sem nenhum: -1.
     */
    private fun proximaNaoMarca(d: String, i: Int): Int {
        var j = i
        while (j < d.length) {
            val cp = d.codePointAt(j)
            if (cp == 0x0654 || Character.getType(cp) != Character.NON_SPACING_MARK.toInt()) return cp
            j += Character.charCount(cp)
        }
        return -1
    }

    /** A regra de sempre para texto só ASCII (o caso comum, sem custo novo: a busca normaliza dezenas de milhares de nomes). */
    private fun normalizarAscii(s: String): String {
        val out = StringBuilder(s.length)
        var separar = false
        for (ch in s) {
            val c = if (ch in 'A'..'Z') ch + 32 else ch
            if (c in 'a'..'z' || c in '0'..'9') {
                if (separar && out.isNotEmpty()) out.append(' ')
                separar = false
                out.append(c)
            } else separar = true
        }
        return out.toString()
    }

    /**
     * Formas de largura cheia/meia (FF00-FFEF, comuns em listas chinesas e japonesas) e as formas de apresentação do árabe
     * (FB50-FDFF e FE70-FEFE, texto copiado de PDF: "ﻗﻨﺎﺓ", o "ﻻ" ligado) viram as normais, por NFKC.
     */
    private fun foldWidth(s: String): String {
        if (s.none { dobraPorNfkc(it) }) return s
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (!dobraPorNfkc(s[i])) { out.append(s[i++]); continue }
            val ini = i
            while (i < s.length && dobraPorNfkc(s[i])) i++
            out.append(Normalizer.normalize(s.substring(ini, i), Normalizer.Form.NFKC))
        }
        return out.toString()
    }

    private fun dobraPorNfkc(c: Char): Boolean =
        c in '\uFF00'..'\uFFEF' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFE'

    /**
     * Chave de "é o mesmo nome?" (juntar séries M3U, juntar o mesmo programa em vários canais): o [normalizar] sem os
     * espaços, ou, num nome sem nenhuma letra nem número ("★★★", "🎬"), o próprio texto sem espaços e em minúscula, para
     * dois nomes só de símbolo diferentes não virarem a mesma chave vazia. Texto latino com letra: a mesma de antes.
     */
    fun sameNameKey(s: String): String =
        normalizar(s).replace(" ", "").ifEmpty { s.filterNot { it.isWhitespace() }.lowercase() }

    private fun ehSeletorDeVariante(cp: Int) = cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF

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

    private const val NADA = 0
    private const val LATINO = 1
    private const val OUTRA = 2
    private const val TATWEEL = 0x0640
    private const val ZWNJ = 0x200C
    private const val ZWJ = 0x200D
    private const val SIGMA_FINAL = 0x03C2
    private const val SIGMA = 0x03C3
    private val SEM_ESPACO = java.util.EnumSet.of(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL, Character.UnicodeScript.BOPOMOFO, Character.UnicodeScript.THAI,
        Character.UnicodeScript.LAO, Character.UnicodeScript.KHMER, Character.UnicodeScript.MYANMAR,
        Character.UnicodeScript.TIBETAN,
    )
    private val SILABICAS = java.util.EnumSet.of(
        Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA,
        Character.UnicodeScript.HANGUL, Character.UnicodeScript.BOPOMOFO,
    )
    /** Escritas cujas marcas (acento, vogal, ponto) saem: as outras guardam a marca como parte da letra. */
    private val MARCAS_SAEM = java.util.EnumSet.of(
        Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.ARABIC,
        Character.UnicodeScript.HEBREW,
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
