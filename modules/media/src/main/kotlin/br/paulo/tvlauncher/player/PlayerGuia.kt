package br.paulo.tvlauncher.player

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/**
 * Player universal, passo 1 (06/11/2026): o guia de programação (EPG) no formato XMLTV, o padrão das listas de IPTV.
 *
 * O arquivo costuma ser enorme (dezenas de MB, às vezes .gz). Por isso é lido em fluxo (XmlPullParser: um elemento
 * por vez, sem carregar o arquivo inteiro na memória) e só guarda o que interessa: os canais da lista do usuário,
 * numa janela de tempo curta. O parser vem de fora (na TV, android.util.Xml.newPullParser(); nos testes, o kxml2),
 * para esta classe rodar sem Android.
 */
data class Programa(
    val guiaId: String,      // o "channel" do XMLTV = o tvg-id do canal na lista
    val inicio: Long,        // milissegundos desde 1970 (UTC)
    val fim: Long,
    val titulo: String,
    val descricao: String = "",
    val categoria: String = "",
)

object Xmltv {
    /**
     * Teto de programas guardados (memória). Com a janela de 15 h do PlayerCarga (1 h atrás, 14 h à frente) e ~1 programa
     * por hora, cabem ~4 mil canais com guia; com a janela antiga de 28 h só cabiam ~2 mil, e os canais do fim do
     * arquivo ficavam sem guia nenhum.
     */
    const val MAX_PROGRAMAS = 60_000

    /**
     * Teto quando o guia vai para o banco (GuiaBanco), e não para a memória: aí o limite é só o disco (~300 bytes por
     * programa = ~45 MB no pior caso). Com ele, lista de muitos milhares de canais não perde mais o guia do fim do arquivo.
     */
    const val MAX_PROGRAMAS_BANCO = 150_000

    /** Tamanho máximo da descrição de um programa: a faixa de informação mostra poucas linhas, e cada letra ocupa memória. */
    const val MAX_DESCRICAO = 300

    /** Abre o fluxo já descompactando se for .gz (os 2 primeiros bytes de um gzip são 1F 8B), seja qual for o nome. */
    fun abrir(entrada: InputStream): InputStream {
        val b = BufferedInputStream(entrada)
        b.mark(2)
        val p1 = b.read(); val p2 = b.read()
        b.reset()
        return if (p1 == 0x1f && p2 == 0x8b) GZIPInputStream(b) else b
    }

    /**
     * Lê os programas.
     * @param canais tvg-ids que interessam (vazio = todos)
     * @param desde / ate janela de tempo em ms: só entra programa que termina depois de `desde` e começa antes de `ate`
     */
    /** Mensagem do IOException de quem corta o download no teto de tamanho (PlayerCarga.abrir). */
    const val TETO = "arquivo grande demais"

    fun ler(
        parser: XmlPullParser,
        entrada: InputStream,
        canais: Set<String> = emptySet(),
        desde: Long = Long.MIN_VALUE,
        ate: Long = Long.MAX_VALUE,
    ): List<Programa> {
        val saida = ArrayList<Programa>()
        lerEmFluxo(parser, entrada, canais, desde, ate, MAX_PROGRAMAS) { saida += it }
        saida.sortWith(compareBy({ it.guiaId }, { it.inicio }))
        return saida
    }

    /**
     * O mesmo que [ler], mas entrega cada programa na hora em que ele termina de ser lido (aoLer), sem montar a lista.
     * É o que o PlayerCarga usa para gravar o guia direto no banco (GuiaBanco): a memória fica do tamanho de UM
     * programa, e não de dezenas de milhares (era o pico que pesava na TV de 2 GB). Devolve quantos programas entregou.
     * Mesmas regras de erro do [ler]: arquivo com defeito no meio ou corte no teto ficam com o que já foi entregue.
     *
     * "Meu time" com alcance de dias (ideia 16): com [aoLerAlem], os programas dos mesmos canais que começam depois de
     * [ate] e antes de [alem] também são lidos e entregues a ele (sem contar no teto). Quem chama guarda só os que casam
     * com as palavras do "Meu time" (MeuTimeAdiante.Coletor).
     */
    fun lerEmFluxo(
        parser: XmlPullParser,
        entrada: InputStream,
        canais: Set<String> = emptySet(),
        desde: Long = Long.MIN_VALUE,
        ate: Long = Long.MAX_VALUE,
        max: Int = MAX_PROGRAMAS,
        alem: Long = Long.MIN_VALUE,
        aoLerAlem: ((Programa) -> Unit)? = null,
        aoLer: (Programa) -> Unit,
    ): Int {
        // DOCDECL desligado de propósito: um guia baixado da internet não pode puxar entidades externas (ataque XXE).
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        // Modo tolerante do kxml (o parser do Android): aceita "&" solto num título ("Tom & Jerry"), comum em guia de IPTV.
        // Sem isso, um único "&" derrubava o guia inteiro. Outro parser que não conheça a opção só ignora.
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        parser.setInput(entrada, null)   // null = respeita o encoding que o próprio arquivo declara
        var lidos = 0
        // Programa já com fim: na janela vai para aoLer; depois dela (até [alem]), para aoLerAlem.
        fun entregar(p: Programa) {
            if (p.fim > desde && p.inicio < ate) { if (lidos < max) { aoLer(p); lidos++ } }
            else if (aoLerAlem != null && p.inicio >= ate && p.inicio < alem) aoLerAlem(p)
        }
        val semFim = SemFim(::entregar)
        try {
            var evento = parser.eventType
            while (evento != XmlPullParser.END_DOCUMENT && lidos < max) {
                if (evento == XmlPullParser.START_TAG && parser.name == "programme") {
                    val canal = parser.getAttributeValue(null, "channel").orEmpty()
                    val inicio = data(parser.getAttributeValue(null, "start"))
                    val fim = data(parser.getAttributeValue(null, "stop"))
                    val doCanal = (canais.isEmpty() || canal in canais) && inicio != null
                    if (doCanal) semFim.chegou(canal, inicio!!)
                    val quer = doCanal && fim != null && fim > inicio!! && fim > desde && inicio < ate
                    val alemDaJanela = !quer && aoLerAlem != null && doCanal &&
                        fim != null && fim > inicio!! && inicio >= ate && inicio < alem
                    // Sem "stop" (o XMLTV deixa): o fim vem do próximo programa do mesmo canal ([SemFim]).
                    val semParada = doCanal && fim == null && inicio!! < maxOf(ate, alem)
                    when {
                        quer -> lerPrograma(parser, canal, inicio!!, fim!!)?.let { aoLer(it); lidos++ }
                        alemDaJanela -> lerPrograma(parser, canal, inicio!!, fim!!)?.let { aoLerAlem!!(it) }
                        semParada -> lerPrograma(parser, canal, inicio!!, inicio + SemFim.SEM_PROXIMO_MS)?.let { semFim.guardar(it) }
                        else -> pularElemento(parser)
                    }
                }
                evento = parser.next()
            }
            semFim.fechar()
        } catch (e: XmlPullParserException) {
            // Arquivo com defeito no meio: fica com o que já leu (antes jogava fora tudo, e o guia sumia).
            // Sem nada lido, o erro sobe: aí o PlayerCarga sabe que este guia não serve.
            semFim.fechar()
            if (lidos == 0) throw e
        } catch (e: RuntimeException) {
            // Achado do fuzz (elevação 2.5): o kxml no modo tolerante lança NumberFormatException em "&#EXTM3U;" (referência
            // numérica estragada). Vale como arquivo com defeito, igual ao de cima.
            semFim.fechar()
            if (lidos == 0) throw XmlPullParserException("XMLTV com defeito: ${e.javaClass.simpleName}")
        } catch (e: IOException) {
            // Passou do teto de tamanho: fica com o que já leu (baixar de novo daria o mesmo corte).
            // Rede que caiu no meio NÃO: o erro sobe para o PlayerCarga tentar de novo (senão um guia pela metade
            // valeria como cache "fresco" por 6 h e os canais do fim do arquivo ficariam sem guia).
            if (e.message == TETO) semFim.fechar()
            if (lidos == 0 || e.message != TETO) throw e
        }
        return lidos
    }

    /**
     * Programas sem o atributo "stop" (caça r27, 03/12/2026). O XMLTV o deixa opcional (o fim é o início do próximo do
     * mesmo canal), e alguns guias (saída crua de tv_grab, fontes grátis) não o mandam; antes esses programas eram todos
     * pulados e o guia inteiro ficava vazio. Guarda UM programa por canal até o próximo daquele canal começar; o último
     * (ou um buraco grande até o próximo) fica com [SEM_PROXIMO_MS]/[MAX_SEM_FIM_MS]. O XMLTV vem em ordem por canal.
     */
    private class SemFim(private val entregar: (Programa) -> Unit) {
        private val pendentes = HashMap<String, Programa>()

        /** Começou um programa de [canal] em [inicio]: o pendente dele termina aí. */
        fun chegou(canal: String, inicio: Long) {
            val p = pendentes.remove(canal) ?: return
            entregar(p.copy(fim = if (inicio > p.inicio) minOf(inicio, p.inicio + MAX_SEM_FIM_MS) else p.inicio + SEM_PROXIMO_MS))
        }

        fun guardar(p: Programa) { pendentes[p.guiaId] = p }

        /** Fim do arquivo: os que ficaram sem próximo vão com a duração padrão. */
        fun fechar() {
            val resto = pendentes.values.toList(); pendentes.clear()
            resto.forEach(entregar)   // já estão com inicio + SEM_PROXIMO_MS
        }

        companion object {
            const val SEM_PROXIMO_MS = 60 * 60_000L
            const val MAX_SEM_FIM_MS = 6 * 60 * 60_000L
        }
    }

    /**
     * Segundo guia (ideia 15): lê um XMLTV EXTRA e entrega só os programas dos canais que a [mescla] traduz para canais
     * nossos (os que ficaram sem programação no guia principal), já com o guiaId NOSSO. Os <channel> (com os
     * display-name) vêm antes dos <programme> no padrão XMLTV: cada um passa pela mescla na hora, nada fica guardado
     * além da tradução dos canais que casaram. Mesmas regras de erro e de teto do [lerEmFluxo].
     */
    fun lerExtraEmFluxo(
        parser: XmlPullParser,
        entrada: InputStream,
        mescla: GuiaExtra.Mescla,
        desde: Long,
        ate: Long,
        max: Int,
        aoLer: (Programa) -> Unit,
    ): Int {
        runCatching { parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false) }
        runCatching { parser.setFeature("http://xmlpull.org/v1/doc/features.html#relaxed", true) }
        parser.setInput(entrada, null)
        var lidos = 0
        // Um programa (lido com o 1º destino) vai para todos os canais nossos que a mescla deu a ele.
        fun entregar(p: Programa) {
            if (p.fim <= desde || p.inicio >= ate) return
            for (d in mescla.destinos(p.guiaId)) { if (lidos >= max) break; aoLer(if (d == p.guiaId) p else p.copy(guiaId = d)); lidos++ }
        }
        val semFim = SemFim(::entregar)
        try {
            var evento = parser.eventType
            while (evento != XmlPullParser.END_DOCUMENT && lidos < max) {
                if (evento == XmlPullParser.START_TAG && parser.name == "channel") {
                    val id = parser.getAttributeValue(null, "id").orEmpty()
                    mescla.canal(id, lerNomes(parser))
                } else if (evento == XmlPullParser.START_TAG && parser.name == "programme") {
                    val canal = parser.getAttributeValue(null, "channel").orEmpty()
                    val destinos = mescla.destinos(canal)
                    val inicio = data(parser.getAttributeValue(null, "start"))
                    val fim = data(parser.getAttributeValue(null, "stop"))
                    if (destinos.isNotEmpty() && inicio != null) semFim.chegou(canal, inicio)
                    val quer = destinos.isNotEmpty() && inicio != null && fim != null && fim > inicio && fim > desde && inicio < ate
                    // Sem "stop": guarda com o id do guia EXTRA (a mescla traduz na entrega) até o próximo do canal.
                    val semParada = destinos.isNotEmpty() && inicio != null && fim == null && inicio < ate
                    if (quer) lerPrograma(parser, destinos[0], inicio!!, fim!!)?.let { p ->
                        for (d in destinos) { if (lidos >= max) break; aoLer(if (d == p.guiaId) p else p.copy(guiaId = d)); lidos++ }
                    } else if (semParada) lerPrograma(parser, canal, inicio!!, inicio + SemFim.SEM_PROXIMO_MS)?.let { semFim.guardar(it) }
                    else pularElemento(parser)
                }
                evento = parser.next()
            }
            semFim.fechar()
        } catch (e: XmlPullParserException) {
            semFim.fechar()
            if (lidos == 0) throw e
        } catch (e: RuntimeException) {   // ver lerEmFluxo (fuzz, elevação 2.5)
            semFim.fechar()
            if (lidos == 0) throw XmlPullParserException("XMLTV com defeito: ${e.javaClass.simpleName}")
        } catch (e: IOException) {
            if (e.message == TETO) semFim.fechar()
            if (lidos == 0 || e.message != TETO) throw e
        }
        return lidos
    }

    /** Os display-name de dentro de um <channel> (no máximo 5); fica parado no </channel>. */
    private fun lerNomes(p: XmlPullParser): List<String> {
        val nomes = ArrayList<String>(2)
        val profundidade = p.depth
        var e = p.next()
        while (!(e == XmlPullParser.END_TAG && p.depth == profundidade) && e != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG) {
                if (p.name == "display-name") p.nextText().trim().let { if (it.isNotEmpty() && nomes.size < 5) nomes += it.take(80) }
                else pularElemento(p)
            }
            e = p.next()
        }
        return nomes
    }

    /** Lê title/desc/category de dentro de um <programme>; fica parado no </programme>. */
    private fun lerPrograma(p: XmlPullParser, canal: String, inicio: Long, fim: Long): Programa? {
        var titulo = ""; var desc = ""; var cat = ""
        val profundidade = p.depth
        var e = p.next()
        while (!(e == XmlPullParser.END_TAG && p.depth == profundidade) && e != XmlPullParser.END_DOCUMENT) {
            if (e == XmlPullParser.START_TAG) {
                when (p.name) {
                    // O 1º título/descrição vence (o XMLTV pode repetir um por idioma).
                    "title" -> p.nextText().trim().let { if (titulo.isEmpty()) titulo = it }
                    "desc" -> p.nextText().trim().let { if (desc.isEmpty()) desc = it.take(MAX_DESCRICAO) }
                    "category" -> p.nextText().trim().let { if (cat.isEmpty()) cat = it }
                    else -> pularElemento(p)
                }
            }
            e = p.next()
        }
        return if (titulo.isEmpty()) null else Programa(canal, inicio, fim, titulo, desc, cat)
    }

    private fun pularElemento(p: XmlPullParser) {
        var nivel = 1
        while (nivel > 0) {
            when (p.next()) {
                XmlPullParser.START_TAG -> nivel++
                XmlPullParser.END_TAG -> nivel--
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    /**
     * Data do XMLTV: "20261105215500 -0300" (fuso opcional; sem fuso = UTC, como manda o formato).
     * Feito à mão em vez de SimpleDateFormat: é chamado milhares de vezes e o SimpleDateFormat é lento e não é seguro
     * entre threads.
     */
    fun data(texto: String?): Long? {
        val t = texto?.trim() ?: return null
        if (t.length < 12 || !t.substring(0, 12).all { it.isDigit() }) return null
        val ano = t.substring(0, 4).toInt(); val mes = t.substring(4, 6).toInt(); val dia = t.substring(6, 8).toInt()
        val hora = t.substring(8, 10).toInt(); val min = t.substring(10, 12).toInt()
        val seg = if (t.length >= 14 && t[12].isDigit() && t[13].isDigit()) t.substring(12, 14).toInt() else 0
        if (mes !in 1..12 || dia !in 1..31 || hora > 23 || min > 59 || seg > 59) return null
        var offsetMin = 0
        // O fuso vem depois dos dígitos, com ou sem espaço ("... -0300", "...-0300", "... +03:00"): alguns guias não põem
        // o espaço, e antes o fuso era ignorado (programas 3 h fora do lugar). Sem os segundos ele começa no 12º dígito.
        val fim = if (t.length >= 14 && t[12].isDigit() && t[13].isDigit()) 14 else 12
        val fuso = t.substring(minOf(fim, t.length)).trim().replace(":", "")
        if (fuso.length == 5 && (fuso[0] == '+' || fuso[0] == '-') && fuso.substring(1).all { it.isDigit() }) {
            offsetMin = fuso.substring(1, 3).toInt() * 60 + fuso.substring(3, 5).toInt()
            if (fuso[0] == '-') offsetMin = -offsetMin
        }
        val dias = diasDesde1970(ano, mes, dia)
        return ((dias * 24 + hora) * 60 + min - offsetMin) * 60_000L + seg * 1000L
    }

    /** Dias entre 01/01/1970 e a data (calendário gregoriano). Fórmula de Howard Hinnant ("days_from_civil"). */
    private fun diasDesde1970(ano: Int, mes: Int, dia: Int): Long {
        val a = if (mes <= 2) ano - 1 else ano
        val era = (if (a >= 0) a else a - 399) / 400
        val anoDaEra = a - era * 400
        val diaDoAno = (153 * (mes + (if (mes > 2) -3 else 9)) + 2) / 5 + dia - 1
        val diaDaEra = anoDaEra * 365 + anoDaEra / 4 - anoDaEra / 100 + diaDoAno
        return era * 146097L + diaDaEra - 719468L
    }
}

// O Guia (consultas com cache por canal), FonteGuia, FonteGuiaMemoria e GuiaConsulta: ProgramGuide.kt (Refatoração G, fase 5).
