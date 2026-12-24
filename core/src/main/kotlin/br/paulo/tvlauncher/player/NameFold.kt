package br.paulo.tvlauncher.player

import java.text.Normalizer

/**
 * A regra única de "nome sem acento, caixa nem pontuação", em qualquer escrita. Nasceu no PlayerFiltro (03/12/2026) e
 * veio para o :core em 24/12/2026 porque o segundo guia ([GuiaExtra]), o canal reserva e a chave dos títulos ainda
 * guardavam só a-z/0-9: "Россия 1" e "НТВ 1" viravam os dois "1" e eram tratados como o mesmo canal.
 */
object NameFold {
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
     * Pedaço no meio de nome em escrita sem espaço (CJK, tailandês...): ver PlayerFiltro.insideMatchMinLength.
     */
    fun fold(s: String): String {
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
     * Não é erro de digitação (o árabe não tem essa tolerância, ver PlayerFiltro.allowsTypo): sem isso "شبکه 3" não achava "شبكه 3".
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

    private fun ehSeletorDeVariante(cp: Int) = cp in 0xFE00..0xFE0F || cp in 0xE0100..0xE01EF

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
    /** Escritas cujas marcas (acento, vogal, ponto) saem: as outras guardam a marca como parte da letra. */
    private val MARCAS_SAEM = java.util.EnumSet.of(
        Character.UnicodeScript.GREEK, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.ARABIC,
        Character.UnicodeScript.HEBREW,
    )
}
