package br.paulo.tvlauncher.settings

/**
 * Corpo dos assuntos da Ajuda (aj_<id>_texto e aj_<id>_texto_play) fora do resources.arsc (04/12/2026, refatoração G).
 * Era 1,2 MB das 28 línguas dentro do arsc, que a TV de 32 bits mapeia no system_server; em assets/help/ o Android
 * só lê o arquivo da língua quando a Ajuda abre. Os títulos e resumos continuam em res/values(-xx)/strings_ajuda.xml.
 *
 * Nome de menu dentro do texto se escreve `{@cfgg_g5}` (ver [referencias]), nunca copiado.
 *
 * Os arquivos têm o MESMO formato de um strings.xml (`<string name="...">texto</string>`, com \n, \' e &lt;), para
 * quem traduz não mudar nada. Esta é a parte pura, testada na JVM: tira os textos de um arquivo e desfaz os escapes
 * do jeito que o aapt2 fazia (HelpTextTest compara com o que o aapt2 gerava antes da mudança).
 *
 * Qual arquivo ler: cada res/values(-xx)/strings_ajuda.xml tem aj_lingua com o nome da sua pasta ("values-pt"). O
 * Android resolve esse texto como qualquer outro (pt-PT, in, zh-CN, língua sem tradução -> "values"), então a Ajuda
 * escolhe a língua exatamente como antes.
 */
object HelpText {
    /** Pasta dos arquivos em assets. */
    const val PASTA = "help"

    /** Caminho em assets do arquivo da pasta de recursos [pasta] ("values", "values-pt"...). */
    fun arquivo(pasta: String): String = "$PASTA/$pasta.xml"

    private val STRING = Regex("""<string\s+name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
    private val COMENTARIO = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)

    /** Os textos de um arquivo, já sem escapes: nome -> texto como o getString devolvia. */
    fun ler(xml: String): Map<String, String> =
        STRING.findAll(COMENTARIO.replace(xml, "")).associate { it.groupValues[1] to desfazer(entidades(it.groupValues[2])) }

    /** O texto de [nome]: o da língua; se ela não tiver, o inglês (como o Android faz com um recurso sem tradução). */
    fun escolher(nome: String, lingua: Map<String, String>?, ingles: Map<String, String>): String =
        lingua?.get(nome) ?: ingles[nome] ?: ""

    private val REFERENCIA = Regex("""\{@(\w+)\}""")

    /**
     * Troca cada `{@nome}` pelo texto do recurso [nome] na língua da tela. Caminho de menu escrito no manual usa isto:
     * é o mesmo nome que o menu mostra, então renomear um grupo não deixa a Ajuda mandando a um lugar que não existe.
     */
    fun referencias(texto: String, nome: (String) -> String): String =
        if ("{@" !in texto) texto else REFERENCIA.replace(texto) { nome(it.groupValues[1]) }

    /** Entidades XML (&lt; &gt; &amp; &quot; &apos; e &#...;), como o leitor de XML faria. */
    fun entidades(t: String): String {
        if ('&' !in t) return t
        return Regex("""&(#x[0-9a-fA-F]+|#[0-9]+|lt|gt|amp|quot|apos);""").replace(t) { m ->
            when (val e = m.groupValues[1]) {
                "lt" -> "<"; "gt" -> ">"; "amp" -> "&"; "quot" -> "\""; "apos" -> "'"
                else -> String(Character.toChars(if (e.startsWith("#x")) e.drop(2).toInt(16) else e.drop(1).toInt()))
            }
        }
    }

    /**
     * Os escapes de um texto de recurso, como o aapt2: \n \t \uXXXX e \ seguido de qualquer outro caractere (\' \" \\ \@ \?)
     * viram o caractere; aspas retas sem barra abrem e fecham um trecho literal (e somem); fora delas, espaços,
     * tabulações e quebras seguidos viram um espaço só, e as pontas do texto perdem o espaço.
     */
    fun desfazer(t: String): String {
        val sb = StringBuilder(t.length)
        var aspas = false
        var espaco = false   // o último caractere posto foi um espaço que veio de espaço em branco do arquivo
        var soltoIni = 0     // espaços do arquivo (não escapados nem entre aspas) no começo: o aapt2 os tira
        var soltoFim = 0     // e no fim
        var i = 0
        while (i < t.length) {
            val c = t[i]
            when {
                c == '\\' && i + 1 < t.length -> {
                    val n = t[i + 1]
                    i += 2
                    when (n) {
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        'u' -> {
                            val hex = t.substring(i, minOf(i + 4, t.length))
                            val cp = hex.toIntOrNull(16)
                            if (hex.length == 4 && cp != null) { sb.append(cp.toChar()); i += 4 } else sb.append('u')
                        }
                        else -> sb.append(n)
                    }
                    espaco = false; soltoFim = 0
                    continue
                }
                c == '"' -> { aspas = !aspas; espaco = false }
                !aspas && (c == ' ' || c == '\t' || c == '\n' || c == '\r') -> {
                    if (!espaco) { sb.append(' '); espaco = true; if (sb.length == 1) soltoIni = 1; soltoFim = 1 }
                }
                else -> { sb.append(c); espaco = false; soltoFim = 0 }
            }
            i++
        }
        // Tira só o espaço das pontas que veio do arquivo; o escapado (\n no fim) e o entre aspas ficam.
        return if (soltoIni + soltoFim >= sb.length) "" else sb.substring(soltoIni, sb.length - soltoFim)
    }
}
