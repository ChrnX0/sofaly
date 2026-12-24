package br.paulo.tvlauncher.settings

import br.paulo.tvlauncher.optText
import org.json.JSONObject
import java.util.Base64

/**
 * "Tema por QR" (degrau 1, proposta da brainstorm, 15/11/2026): o visual da TV vira um código curto que cabe num QR.
 * A TV mostra o QR; o celular abre a página pública com o código (site/visual.html), que mostra o que ele muda e deixa
 * copiar; na outra TV, o código entra pelo painel web ou pelo adb. A comunidade pode trocar visuais como links.
 *
 * O que entra: só ajustes (tema, tamanho do texto, pacote de ícones, cor do fundo, brilho e contraste do
 * "Meu fundo"; desde 21/11/2026 também a letra e o ajuste fino). 21/11/2026: cartões (s), transparência (v), grade (g) e pilhas (p) saíram com a HOME antiga; um código
 * antigo que os traga continua válido, essas chaves só são ignoradas. Arquivo de foto ou vídeo NÃO entra: não cabe num QR e é da pessoa. Nada de nome, conta ou rede.
 *
 * Formato: "sofaly-visual:1:" + Base64 URL-safe (sem "=") do JSON. Leitura tolerante: chave desconhecida é ignorada e
 * valor fora da faixa vira null (não aplica), para um código feito à mão não estragar a TV. Puro (VisualCodigoTest).
 * 17/11/2026 (revisão, T4): o prefixo passou de "onetv-visual:1:" para "sofaly-visual:1:"; o antigo continua aceito na
 * leitura, para não quebrar QR já gerado. Também 17/11 (1b): [PRONTOS], a galeria de visuais prontos (TV e site).
 * 24/11/2026 (extensões, proposta B): "Meu fundo" por link ("u"): um endereço https de uma FOTO (jpg, png ou webp) que a
 * outra TV baixa e põe como fundo. É só dado (imagem), nunca código: cabe nas regras da Play. O arquivo da pessoa
 * continua fora; só viaja o link de uma foto que já está pública na internet.
 */
object VisualCodigo {
    const val PREFIXO = "sofaly-visual:1:"
    /** Prefixo dos códigos gerados antes de 17/11/2026: só leitura. */
    const val PREFIXO_ANTIGO = "onetv-visual:1:"
    const val MAX_CHARS = 1200
    val TEMAS = setOf("ESCURO", "GALERIA", "CEU", "MEU")   // CEU: "Céu de verdade" (#180)

    data class Visual(
        val tema: String? = null,
        val texto: Int? = null,          // uma de TamanhoTexto.OPCOES
        val icones: String? = null,      // pacote do pacote de ícones ("" = nenhum)
        val corDoFundo: Boolean? = null,
        val brilho: Int? = null,
        val contraste: Int? = null,
        /** Letra (FontChoice: id da fonte; a outra TV baixa do Google Fonts). 21/11/2026. */
        val letra: String? = null,
        /** Ajuste fino (CardStyle, ClockStyle, BackgroundStyle): chave curta -> posição na lista. Ver [FINO]. */
        val fino: Map<String, Int>? = null,
        /** "Meu fundo" por link: https de uma foto ([fundoLink] confere). 24/11/2026. */
        val fundo: String? = null,
    )

    const val MAX_LINK = 300

    /** Link de foto aceito: https, curto, sem espaço, terminando (antes de ? ou #) em .jpg, .jpeg, .png ou .webp. */
    fun fundoLink(t: String?): String? {
        val u = t?.trim() ?: return null
        if (!u.startsWith("https://") || u.length > MAX_LINK || u.any { it.isWhitespace() || it.isISOControl() }) return null
        val host = u.removePrefix("https://").substringBefore('/').substringBefore('?')
        if (host.isEmpty() || '@' in host || !host.contains('.')) return null
        val caminho = u.removePrefix("https://").substringAfter('/', "").substringBefore('?').substringBefore('#').lowercase()
        return u.takeIf { listOf(".jpg", ".jpeg", ".png", ".webp").any { caminho.endsWith(it) } }
    }

    /**
     * As chaves do ajuste fino no código e quantas opções cada uma tem (valor fora vira "não aplica"). Curtas para caber no
     * QR: hora (formato, cor), destaque, cantos, brilho, tamanho da cruz, fundo (tintura, cor, desfoque, transição).
     */
    val FINO = linkedMapOf("hf" to 5, "hc" to 5, "ac" to 5, "co" to 3, "gl" to 3, "sz" to 3, "bt" to 4, "bc" to 5, "bb" to 3, "bf" to 3)

    fun codificar(v: Visual): String {
        val j = JSONObject()
        v.tema?.let { j.put("t", it) }; v.texto?.let { j.put("x", it) }; v.icones?.let { j.put("i", it) }
        v.corDoFundo?.let { j.put("c", it) }
        v.brilho?.let { j.put("b", it) }; v.contraste?.let { j.put("k", it) }
        v.letra?.let { j.put("f", it) }
        v.fino?.takeIf { it.isNotEmpty() }?.let { m -> j.put("a", JSONObject().apply { m.forEach { (k, n) -> put(k, n) } }) }
        fundoLink(v.fundo)?.let { j.put("u", it) }
        return PREFIXO + Base64.getUrlEncoder().withoutPadding().encodeToString(j.toString().toByteArray(Charsets.UTF_8))
    }

    /** Aceita o código puro, o [curto] ou um link que o contenha depois de "#" (o da página pública). Null = não é um código nosso. */
    fun decodificar(entrada: String): Visual? {
        val t = entrada.trim().let { s -> s.substringAfter('#', s) }.trim()
        val prefixo = listOf(PREFIXO, PREFIXO_ANTIGO).firstOrNull { t.startsWith(it) } ?: return deCurto(t)
        if (t.length > MAX_CHARS) return null
        val j = runCatching {
            JSONObject(String(Base64.getUrlDecoder().decode(t.removePrefix(prefixo)), Charsets.UTF_8))
        }.getOrNull() ?: return null
        fun int(k: String, ok: (Int) -> Boolean) = if (j.has(k)) j.optInt(k, Int.MIN_VALUE).takeIf(ok) else null
        fun bool(k: String) = if (j.has(k)) j.opt(k) as? Boolean else null
        return Visual(
            tema = j.optText("t", "").takeIf { it in TEMAS },
            texto = int("x") { it in TamanhoTexto.OPCOES },
            icones = if (j.has("i")) j.optText("i").takeIf { it.isEmpty() || Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+").matches(it) } else null,
            corDoFundo = bool("c"),
            brilho = int("b") { it in -100..100 },
            contraste = int("k") { it in -100..100 },
            letra = j.optText("f", "").takeIf { Regex("[a-z0-9]{2,20}").matches(it) },
            fino = j.optJSONObject("a")?.let { a ->
                FINO.mapNotNull { (k, n) -> if (a.has(k)) a.optInt(k, -1).takeIf { it in 0 until n }?.let { k to it } else null }.toMap()
                    .takeIf { it.isNotEmpty() }
            },
            fundo = fundoLink(j.optText("u", "")),
        )
    }

    // ---- código curto (22/12/2026)

    /**
     * O mesmo visual em 12 letras e números ("K7QF-2M9X-R4TB"), para digitar com o controle na outra TV. Por quê: a outra TV
     * pede um código, mas esta só mostrava um QR, e TV não lê QR; o código comprido tem umas 200 letras.
     *
     * Como cabe: cada ajuste é uma escolha entre poucas (tema: 4; brilho: 201...). Tratando cada escolha como um "dígito" de
     * base própria, tudo vira um número só, menor que 2^50 ([paraNumero]). O número é gravado em base 32.
     *
     * Erro de digitação: o que se grava é número × 1021 + 1. Na volta, o resto da divisão por 1021 tem de ser 1 (ou o
     * [RESTO_MENOR]). Como 1021 é
     * primo, trocar UMA letra ou inverter duas vizinhas sempre muda o resto: a TV diz "código inválido", não aplica outro visual.
     *
     * Fica de fora o que não cabe: o pacote de ícones e o fundo por link (continuam no QR); a outra TV mantém os dela.
     */
    fun curto(v: Visual): String {
        val menor = v.texto in TEXTOS_MENORES
        var n = paraNumero(v, if (menor) TEXTOS_MENORES else TEXTOS_CURTO) * PRIMO + (if (menor) RESTO_MENOR else RESTO)
        val c = CharArray(TAMANHO_CURTO)
        for (i in c.indices.reversed()) { c[i] = LETRAS[(n % 32).toInt()]; n /= 32 }
        return String(c).chunked(4).joinToString("-")
    }

    private const val TAMANHO_CURTO = 12
    private const val PRIMO = 1021L
    private const val RESTO = 1L
    /**
     * O resto dos códigos com letra MENOR (80 e 90, que entraram no app depois do código curto): o mesmo "dígito" do texto
     * passa a contar em [TEXTOS_MENORES]. Assim as bases não mudam e todo código já anotado abre o mesmo visual. Por que 35:
     * nenhuma letra trocada nem inversão de vizinhas leva um código do resto 1 ao 35 (nem de volta), então o erro de
     * digitação continua sendo recusado. TV antiga lê um destes como "código inválido", e não como outro visual.
     */
    private const val RESTO_MENOR = 35L
    /** Base 32 de Crockford: sem I, L, O e U, que se confundem com 1 e 0 na tela. Quem digitar O, I ou L é entendido. */
    private const val LETRAS = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

    // A ORDEM destas listas faz parte do código: só acrescentar no fim (e, nas letras, até 63), nunca reordenar nem mudar
    // [FINO]. Senão um código já anotado abriria outro visual (VisualCodigoTest.curtoNaoMuda).
    private val TEMAS_CURTO = listOf("ESCURO", "GALERIA", "CEU", "MEU")
    private val TEXTOS_CURTO = listOf(100, 110, 120)
    private val TEXTOS_MENORES = listOf(80, 90)
    val LETRAS_CURTO = listOf("roboto", "nunito", "atkinson", "lexend", "inter", "figtree", "outfit", "dmsans", "jakarta", "manrope",
        "rubik", "quicksand", "comfortaa", "fredoka", "spacegrotesk", "montserrat", "lora")
    private const val VAGAS_LETRA = 64

    /** O tamanho de cada "dígito", na ordem: posição 0 = ajuste ausente. */
    private val BASES: List<Int> = listOf(VAGAS_LETRA, TEMAS_CURTO.size + 1, TEXTOS_CURTO.size + 1, 3, 202, 202) + FINO.values.map { it + 1 }

    private fun paraNumero(v: Visual, textos: List<Int>): Long {
        val d = listOf(
            LETRAS_CURTO.indexOf(v.letra) + 1, TEMAS_CURTO.indexOf(v.tema) + 1, textos.indexOf(v.texto) + 1,
            when (v.corDoFundo) { null -> 0; false -> 1; true -> 2 },
            v.brilho?.takeIf { it in -100..100 }?.let { it + 101 } ?: 0, v.contraste?.takeIf { it in -100..100 }?.let { it + 101 } ?: 0,
        ) + FINO.map { (k, n) -> v.fino?.get(k)?.takeIf { it in 0 until n }?.let { it + 1 } ?: 0 }
        return d.zip(BASES).fold(0L) { n, (digito, base) -> n * base + digito }
    }

    private fun deCurto(texto: String): Visual? {
        val t = texto.uppercase(java.util.Locale.ROOT).filterNot { it == '-' || it.isWhitespace() }
            .replace('O', '0').replace('I', '1').replace('L', '1')
        if (t.length != TAMANHO_CURTO || t.any { it !in LETRAS }) return null
        val bruto = t.fold(0L) { n, c -> n * 32 + LETRAS.indexOf(c) }   // 12 x 5 = 60 bits: cabe num Long
        val textos = when (bruto % PRIMO) { RESTO -> TEXTOS_CURTO; RESTO_MENOR -> TEXTOS_MENORES; else -> return null }
        var n = bruto / PRIMO
        val d = IntArray(BASES.size)
        for (i in d.indices.reversed()) { d[i] = (n % BASES[i]).toInt(); n /= BASES[i] }
        if (n != 0L) return null   // sobrou número: não saiu de [curto]
        return Visual(
            letra = LETRAS_CURTO.getOrNull(d[0] - 1), tema = TEMAS_CURTO.getOrNull(d[1] - 1), texto = textos.getOrNull(d[2] - 1),
            corDoFundo = when (d[3]) { 0 -> null; 1 -> false; else -> true },
            brilho = (d[4] - 101).takeIf { d[4] > 0 }, contraste = (d[5] - 101).takeIf { d[5] > 0 },
            fino = FINO.keys.mapIndexedNotNull { i, k -> d[6 + i].takeIf { it > 0 }?.let { k to it - 1 } }.toMap().takeIf { it.isNotEmpty() },
        )
    }

    /**
     * Visuais prontos (revisão dos degraus, 1b, 17/11/2026): a galeria do site (site/visual.html, que repete estes códigos;
     * VisualCodigoTest confere que batem). Na TV, desde a barra única, quem faz isso é o HomeLooks (Configurações).
     * Não mexem em pacote de ícones (é escolha da pessoa) e não usam "Meu fundo" (pede arquivo).
     */
    data class Pronto(val id: String, val visual: Visual)

    val PRONTOS: List<Pronto> = listOf(
        Pronto("classico", Visual(tema = "ESCURO", texto = 100, corDoFundo = false)),
        Pronto("leitura", Visual(tema = "ESCURO", texto = 120, corDoFundo = false)),
        Pronto("galeria", Visual(tema = "GALERIA", texto = 100, corDoFundo = false)),
        Pronto("galeria_grande", Visual(tema = "GALERIA", texto = 110, corDoFundo = false)),
        Pronto("cores", Visual(tema = "ESCURO", texto = 100, corDoFundo = true)),
    )
}
