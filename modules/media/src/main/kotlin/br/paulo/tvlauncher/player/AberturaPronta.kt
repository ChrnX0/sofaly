package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.ClockAge
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * Abertura pulada sem ninguém marcar (elevação 6.3, onda 1, 17/11/2026): as REGRAS (AberturaProntaTest). A parte de
 * rede é o AberturaProntaTv.
 *
 * Fonte: IntroDB (introdb.app), banco comunitário de marcações de abertura, leitura sem chave e sem conta. Termos lidos
 * em 17/11/2026 (https://introdb.app/docs/terms): "Commercial apps with reasonable usage" é PERMITIDO; proibido varrer a
 * API em massa e passar do limite; atribuição "appreciated but not required" pela API (o crédito vai nas Licenças).
 * Pedimos UM episódio por vez, só quando a pessoa abre o episódio, e guardamos a resposta (inclusive "não tem").
 *
 * TheIntroDB (theintrodb.org) fica de fora por ora: o FAQ diz que uso comercial precisa de licença
 * (commercial@theintrodb.org) e a API pede chave. Entra quando o Paulo tiver a resposta deles.
 *
 * A marcação manual (AberturaSerie) continua de reserva: sem marcação do banco, vale a da pessoa.
 */
object AberturaPronta {
    const val URL = "https://api.introdb.app/segments"
    /** Abaixo disso a marcação é palpite de pouca gente: melhor não pular errado. */
    const val CONFIANCA_MIN = 0.6
    /** "Não tem marcação" é perguntado de novo depois de uma semana (alguém pode ter marcado). */
    const val REPERGUNTAR_MS = 7L * 24 * 3600 * 1000

    fun url(imdb: String, temporada: Int, episodio: Int): String? {
        if (!InfoExterna.idImdbValido(imdb) || temporada < 0 || episodio <= 0) return null
        return "$URL?imdb_id=$imdb&season=$temporada&episode=$episodio"
    }

    /** O trecho da abertura na resposta, ou null (sem marcação, pouca confiança, ou "este episódio não tem abertura"). */
    fun ler(json: String?): AberturaSerie.Marca? {
        val o = TmdbJson.top(json ?: return null, IntroDbReply.serializer()) ?: return null
        if (o.noIntro == true) return null
        val raw = o.intro as? JsonObject ?: return null
        val i = TmdbJson.objeto(raw, IntroDbIntro.serializer()) ?: return null
        if ((i.confidence ?: 1.0) < CONFIANCA_MIN) return null
        // Campo presente e ilegível derruba a marcação inteira (como o getLong/getDouble de antes).
        val ini = if ("start_ms" in raw) i.startMs ?: return null else ((i.startSec ?: return null) * 1000).toLong()
        val fim = if ("end_ms" in raw) i.endMs ?: return null else ((i.endSec ?: return null) * 1000).toLong()
        return AberturaSerie.Marca(ini, fim).takeIf { AberturaSerie.valida(it) }
    }

    /**
     * O cache que a TV grava (AberturaProntaTv, desde 20/11/2026): "<hora>|<resposta crua do IntroDB>" ou "<hora>|-"
     * (não tem marcação). Devolve o corpo guardado ("-" = não tem, e isso ainda vale) ou null = perguntar ao banco.
     * O "não tem" vence em [REPERGUNTAR_MS]; uma resposta guardada não vence (o cache inteiro recomeça quando enche).
     */
    fun doCache(guardado: String?, agora: Long): String? {
        val em = guardado?.substringBefore('|')?.toLongOrNull() ?: return null
        val corpo = guardado.substringAfter('|', "")
        return corpo.takeIf { it.isNotEmpty() && (it != "-" || ClockAge.of(em, agora) < REPERGUNTAR_MS) }
    }

    /** O que vai para o cache: a resposta numa linha só, ou "-" quando não há marcação. */
    fun paraCache(resposta: String?, agora: Long) = "$agora|" + (resposta?.replace('\n', ' ') ?: "-")
}

/** A resposta do IntroDB (/segments), tipada (refatoração G, 02/12/2026; golden em IntroTmdbJsonTest). */
@Serializable class IntroDbReply(@SerialName("no_intro") val noIntro: TmBool = null, val intro: JsonElement? = null)

@Serializable class IntroDbIntro(
    val confidence: TmNumber = null,
    @SerialName("start_ms") val startMs: TmLong = null,
    @SerialName("end_ms") val endMs: TmLong = null,
    @SerialName("start_sec") val startSec: TmNumber = null,
    @SerialName("end_sec") val endSec: TmNumber = null,
)
