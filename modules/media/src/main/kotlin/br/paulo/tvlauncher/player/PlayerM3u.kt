package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ShortText
import br.paulo.tvlauncher.TvDeVolta
import java.io.Reader

/**
 * Player universal, passo 1 (06/11/2026): o que o player sabe de um canal, e a leitura de listas M3U.
 *
 * Só lógica pura (sem Android), para testar no computador (app/src/test/.../PlayerM3uTest.kt).
 * O launcher NÃO traz lista nem fonte nenhuma: só lê a que o usuário cadastrar (repo público, ver o estudo).
 */
data class Canal(
    val id: String,            // chave estável do canal dentro da conta (tvg-id, stream_id do Xtream ou IdCanal.estavel)
    val nome: String,
    val numero: Int,           // número para digitar no controle/celular (tvg-chno, ou a ordem na lista)
    val grupo: String = "",    // "group-title" da lista (ex.: Esportes)
    val logo: String = "",     // URL do logotipo (tvg-logo), pode vir vazia
    val url: String,           // endereço do vídeo (http/https; rtmp/udp ficam de fora, ver M3u.urlAceita)
    val guiaId: String = "",   // tvg-id: liga o canal ao guia XMLTV
    val agenteUsuario: String = "",  // algumas listas exigem um "User-Agent" próprio (#EXTVLCOPT:http-user-agent)
    val arquivoDias: Int = 0,  // TV de volta: quantos dias o servidor guarda (tv_archive / catchup-days); 0 = não tem
    val adicionado: Long = 0,  // quando entrou na lista (Xtream "added", segundos desde 1970); 0 = não informado
    // guiaId que o provedor repetiu em canais sem relação e foi descartado (SharedGuideId); vazio = nada descartado.
    // Barra também o guia curto do servidor, que resolveria pelo mesmo id ruim.
    val droppedGuideId: String = "",
)

object M3u {
    /** Teto de canais por lista: uma lista gigante (100 mil linhas) não pode derrubar a TV de 2 GB. */
    const val MAX_CANAIS = 20_000

    /**
     * Teto de letras guardadas por nome, grupo e id do guia (caça de 04/12/2026). Um servidor quebrado pode mandar nomes
     * de 1 MB: 400 deles enchiam a memória do app. O id do canal continua calculado com o nome inteiro (ver [curto]).
     */
    const val MAX_NOME = 200

    /**
     * Teto de uma linha da lista. Nenhuma linha de verdade passa de poucos KB (a URL com token incluída); uma linha maior é
     * o JSON de um painel Xtream colado como M3U, ou lixo. [linhas] descarta o excesso sem montar o texto.
     */
    const val MAX_LINHA = 64 * 1024

    /**
     * As linhas de [r] (fim \n, \r ou \r\n), como o readLine, mas uma linha com mais de [max] letras vira "" sem ser
     * montada: o readLine guardava a linha inteira (60 MB de texto para 30 MB de arquivo, e o dobro enquanto crescia).
     * Um \r\n dá uma linha vazia a mais, que [ler] ignora.
     */
    fun linhas(r: Reader, max: Int = MAX_LINHA): Sequence<String> = sequence {
        val buf = CharArray(8192)
        val sb = StringBuilder()
        var grande = false
        while (true) {
            val n = r.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val c = buf[i]
                if (c == '\n' || c == '\r') {
                    yield(if (grande) "" else sb.toString())
                    sb.setLength(0); grande = false
                } else if (!grande) {
                    sb.append(c)
                    if (sb.length > max) { grande = true; sb.setLength(0) }
                }
            }
        }
        if (grande || sb.isNotEmpty()) yield(if (grande) "" else sb.toString())
    }

    /** Até [max] letras, sem partir um emoji ao meio e sem controle de direção solto (um "‮" virava a linha). */
    fun curto(s: String, max: Int = MAX_NOME): String = ShortText.name(s, max).trimEnd()

    /**
     * O primeiro número livre a partir de [inicio], para quem numera em sequência. Lembra onde parou: como os números só
     * entram e o [inicio] só cresce, a resposta nunca volta para trás, e a busca continua de onde a anterior acabou.
     * Antes cada canal recomeçava da sua posição: com 10 mil canais pedindo os números 10001..20000 e outros 10 mil sem
     * número, eram 100 milhões de consultas (segundos de carga travada na TV).
     */
    class Numeracao {
        val usados = HashSet<Int>()
        private var ultimo = 0

        fun livre(inicio: Int): Int {
            var n = maxOf(inicio, ultimo)
            while (n in usados) n++
            ultimo = n
            return n
        }
    }

    /**
     * Lê o texto de uma lista M3U/M3U8 "estendida" e devolve os canais na ordem do arquivo.
     *
     * Formato (uma entrada = duas linhas, mais linhas de opção opcionais no meio):
     *   #EXTINF:-1 tvg-id="c1" tvg-logo="http://..." group-title="Notícias",Canal 1
     *   http://servidor/canal1.m3u8
     * Linhas desconhecidas são ignoradas, em vez de dar erro: as listas de verdade vêm cheias de variações.
     */
    fun ler(texto: String): List<Canal> = ler(texto.lineSequence())

    /**
     * O mesmo, linha por linha: o PlayerCarga passa as linhas direto da rede (sem montar o texto inteiro na memória,
     * que numa lista de 30 MB ocupava o dobro disso).
     */
    fun ler(linhas: Sequence<String>): List<Canal> {
        val canais = ArrayList<Canal>()
        val numeracao = Numeracao()
        val numerosUsados = numeracao.usados
        var info: Map<String, String>? = null   // atributos do último #EXTINF, esperando a linha da URL
        var nome = ""
        var grupoExtgrp = ""                    // #EXTGRP: outra forma de dizer o grupo
        var agente = ""
        // removePrefix("﻿"): arquivo salvo no Windows às vezes começa com a "marca de ordem de bytes" (BOM)
        var primeira = true
        for (bruta in linhas) {
            // trim também tira o \r das linhas com fim CRLF; o BOM só pode vir no começo da 1ª linha
            val linha = (if (primeira) bruta.removePrefix("﻿") else bruta).trim()
            primeira = false
            when {
                linha.isEmpty() -> {}
                linha.startsWith("#EXTINF", ignoreCase = true) -> {
                    val (attrs, n) = lerExtinf(linha)
                    info = attrs; nome = n; grupoExtgrp = ""; agente = ""
                }
                linha.startsWith("#EXTGRP:", ignoreCase = true) -> grupoExtgrp = linha.substring(8).trim()
                linha.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) ->
                    agente = linha.substringAfter('=').trim()
                linha.startsWith("#") -> {}     // #EXTM3U, #KODIPROP etc.: não usamos
                else -> {
                    val a = info ?: continue    // URL solta, sem #EXTINF antes: pula
                    info = null
                    if (!urlAceita(linha)) continue
                    if (canais.size >= MAX_CANAIS) break
                    // Número: tvg-chno quando vem válido e ainda livre; senão, o próximo número livre.
                    val pedido = a["tvg-chno"]?.toIntOrNull()?.takeIf { it in 1..99_999 && it !in numerosUsados }
                    val numero = pedido ?: numeracao.livre(canais.size + 1)
                    numerosUsados += numero
                    val guiaId = a["tvg-id"].orEmpty()
                    val nomeLido = nome.ifEmpty { a["tvg-name"].orEmpty() }
                    val grupo = a["group-title"].orEmpty().ifEmpty { grupoExtgrp }
                    canais += Canal(
                        // Id estável (player-8): tvg-id, nome + categoria, ou resumo da URL. Nunca a URL (token muda, senha vaza).
                        id = IdCanal.estavel(guiaId, nomeLido, grupo, linha),
                        nome = curto(nomeLido).ifEmpty { "Canal $numero" },
                        numero = numero,
                        grupo = curto(grupo),
                        logo = a["tvg-logo"].orEmpty().takeIf { urlAceita(it) }.orEmpty(),
                        url = linha,
                        guiaId = guiaId.takeIf { it.length <= MAX_NOME }.orEmpty(),
                        agenteUsuario = curto(agente, 512),
                        arquivoDias = TvDeVolta.dias(a["catchup-days"] ?: a["tvg-rec"] ?: a["timeshift"]),
                    )
                }
            }
        }
        // Dois canais com o mesmo tvg-id (comum: versão HD e SD) não podem ter a mesma chave.
        // Ids prontos (desduplicarIds usa o tvg-id): só depois o guia repetido em canais sem relação é descartado.
        return SharedGuideId.clean(desduplicarIds(canais))
    }

    /**
     * O link do guia que a própria lista anuncia na 1ª linha: `#EXTM3U x-tvg-url="..."` (ou url-tvg="...").
     * Pode vir mais de um separado por vírgula: fica o primeiro http/https. null = a lista não diz.
     */
    fun guiaDaLista(texto: String): String? {
        val cab = texto.removePrefix("﻿").lineSequence().firstOrNull()?.trim() ?: return null
        if (!cab.startsWith("#EXTM3U", ignoreCase = true)) return null
        val attrs = lerExtinf("#EXTM3U:" + cab.substring(7)).first
        val valor = attrs["x-tvg-url"] ?: attrs["url-tvg"] ?: return null
        return valor.split(',').map { it.trim() }.firstOrNull { urlAceita(it) }
    }

    /** Só http e https: o Media3 toca esses, e um "file://" numa lista baixada da internet poderia ler arquivo da TV. */
    fun urlAceita(url: String): Boolean {
        val u = url.trim().lowercase()
        return (u.startsWith("http://") || u.startsWith("https://")) && u.length > 10 && u.none { it.isWhitespace() || it.isISOControl() }
    }

    /**
     * Separa os atributos (chave="valor") e o nome que vem depois da última vírgula FORA das aspas.
     * Ex.: `#EXTINF:-1 tvg-name="A, B" group-title="X",Nome do canal` -> ({tvg-name=A, B, group-title=X}, "Nome do canal")
     */
    fun lerExtinf(linha: String): Pair<Map<String, String>, String> {
        val corpo = linha.substringAfter(':', "")
        val attrs = HashMap<String, String>()
        var i = 0
        var dentroAspas = false
        var simples = false   // dentro de um valor 'entre aspas simples' (só abre logo depois do "=")
        var virgula = -1
        // 1ª volta: acha a vírgula que separa atributos do nome (a primeira fora de aspas)
        while (i < corpo.length) {
            val c = corpo[i]
            if (simples) { if (c == '\'') simples = false }
            else if (c == '"') dentroAspas = !dentroAspas
            else if (c == '\'' && !dentroAspas && i > 0 && corpo[i - 1] == '=') simples = true
            else if (c == ',' && !dentroAspas) { virgula = i; break }
            i++
        }
        val parteAttrs = if (virgula >= 0) corpo.substring(0, virgula) else corpo
        val nome = if (virgula >= 0) corpo.substring(virgula + 1).trim() else ""
        // 2ª volta: chave="valor" (aspas duplas). Regex simples basta aqui porque o valor não tem aspas dentro.
        ATRIBUTO.findAll(parteAttrs).forEach {
            val g = it.groupValues
            attrs[g[1].lowercase()] = (g[2].ifEmpty { g[3].ifEmpty { g[4] } }).trim()
        }
        return attrs to nome
    }

    /**
     * chave="valor" (também 'valor' e valor sem aspas, que algumas listas usam; caça de 10/12/2026). O "(?<!...)" só deixa a chave começar no INÍCIO de uma palavra, e o "++" não volta atrás: assim a
     * busca é linear. Antes (fuzz de 10/11/2026), uma linha #EXTINF com 300 mil letras sem "=" fazia a expressão tentar
     * de novo a partir de cada letra (tempo quadrático: a carga da lista travava por minutos).
     */
    private val ATRIBUTO = Regex("""(?<![A-Za-z0-9_-])([A-Za-z0-9_-]++)\s*+=\s*+(?:"([^"]*+)"|'([^']*+)'|([^\s"',=]++))""")

    fun desduplicarIds(canais: List<Canal>): List<Canal> {
        // Id pelo nome + categoria repetido (HD/SD, reserva): desempata pelo resumo da URL sem segredo, não pela posição,
        // senão a lista mudar de ordem passaria o favorito e o bloqueio para o outro canal. tvg-id repetido segue com
        // "#2", "#3" como antes de 10/11 (favoritos antigos usam esse id). Canal sozinho que ganha uma cópia (ou a perde)
        // muda de id ("n:x|g" <-> "n:x|g#<url>"): IdCanal.migrar leva o bloqueio e o favorito junto (caça r27).
        val contagem = canais.groupingBy { it.id }.eachCount()
        val desempatados = canais.map { c ->
            if ((contagem[c.id] ?: 0) > 1 && IdCanal.porNome(c.id)) c.copy(id = "${c.id}#${IdCanal.resumoUrl(c.url)}") else c
        }
        val usados = HashSet<String>()
        val proximo = HashMap<String, Int>()   // próximo sufixo a tentar para cada id (não recomeça do #2 a cada repetido)
        return desempatados.map { c ->
            if (usados.add(c.id)) return@map c  // 1ª vez deste id: fica como está
            // Repetido: "id#2", "id#3"... pulando os que JÁ existem (fuzz de 10/11/2026: um tvg-id "a#2" de verdade na
            // lista colidia com o "a#2" inventado para o 2º "a", e dois canais ficavam com a mesma chave).
            var n = proximo[c.id] ?: 2
            while (!usados.add("${c.id}#$n")) n++
            proximo[c.id] = n + 1
            c.copy(id = "${c.id}#$n")
        }
    }
}
