package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.ApiJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.nullable
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * As fichas do painel Xtream (get_vod_info e get_series_info) que [Vod] e [PlayerSeries] leem, tipadas (refatoração G,
 * 02/12/2026); antes eram JSONObject campo a campo. Os painéis variam muito (número em texto, vírgula decimal, imagem
 * como texto ou lista), então cada campo é tolerante como os opt* de antes. Diferença de propósito: null num campo de
 * texto conta como ausente (o optString já dava "null", que o leitor jogava fora; aqui nem chega). Golden:
 * XtreamJsonTest, contra o leitor antigo.
 */

/** Número como o numero() de antes: número, ou texto com número (vírgula decimal vale, espaços nas pontas também). */
object XtreamNumber : KSerializer<Double?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("XtreamNumber", PrimitiveKind.DOUBLE).nullable

    override fun deserialize(decoder: Decoder): Double? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeDouble()
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        if (p.isString) return p.content.trim().replace(',', '.').toDoubleOrNull()
        if (p.content == "true" || p.content == "false") return null
        return p.content.toLongOrNull()?.toDouble() ?: p.content.toDoubleOrNull()
    }

    override fun serialize(encoder: Encoder, value: Double?) {
        if (value == null) encoder.encodeNull() else encoder.encodeDouble(value)
    }
}

/** Id do TMDB como o tmdbDoXtream de antes: número (truncado) ou texto com um inteiro; quem lê confere a faixa. */
object XtreamTmdb : KSerializer<Long?> {
    override val descriptor: SerialDescriptor = PrimitiveSerialDescriptor("XtreamTmdb", PrimitiveKind.LONG).nullable

    override fun deserialize(decoder: Decoder): Long? {
        val e = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return decoder.decodeLong()
        val p = e as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        if (p.isString) return p.content.trim().toLongOrNull()
        if (p.content == "true" || p.content == "false") return null
        return p.content.toLongOrNull() ?: p.content.toDoubleOrNull()?.toLong()
    }

    override fun serialize(encoder: Encoder, value: Long?) {
        if (value == null) encoder.encodeNull() else encoder.encodeLong(value)
    }
}

typealias XtNumber = @Serializable(with = XtreamNumber::class) Double?
typealias XtTmdb = @Serializable(with = XtreamTmdb::class) Long?

/** O "info" de uma ficha (filme ou série) e o "movie_data" do filme. Só os campos lidos. */
@Serializable class XtreamInfo(
    val plot: TmText = null,
    val description: TmText = null,
    val cast: TmText = null,
    val actors: TmText = null,
    val director: TmText = null,
    @SerialName("youtube_trailer") val youtubeTrailer: TmText = null,
    val genre: TmText = null,
    val duration: TmText = null,
    @SerialName("duration_secs") val durationSecs: XtNumber = null,
    val releasedate: TmText = null,
    @SerialName("release_date") val releaseDate: TmText = null,
    /** Texto solto ou lista de textos, conforme o painel ([XtreamJson.cenas]). */
    @SerialName("backdrop_path") val backdropPath: JsonElement? = null,
    val tmdb: XtTmdb = null,
    @SerialName("tmdb_id") val tmdbId: XtTmdb = null,
)

/** Um episódio de get_series_info (o "id" fica na árvore: o texto dele segue o JSONObject, ver [XtreamJson.id]). */
@Serializable class XtreamEpisode(
    val season: XtNumber = null,
    @SerialName("episode_num") val episodeNum: XtNumber = null,
    val title: TmText = null,
    @SerialName("container_extension") val containerExtension: TmText = null,
)

object XtreamJson {
    /** O texto de um campo como o optString(k, "").trim() de antes, sem o "null". */
    fun txt(s: String?): String = s?.trim()?.takeIf { it != "null" }.orEmpty()

    /** O id do TMDB de uma ficha: "tmdb", senão "tmdb_id" (só de 1 a 99.999.999). */
    fun tmdb(i: XtreamInfo?): Int? =
        listOf(i?.tmdb, i?.tmdbId).firstOrNull { it != null && it in 1..99_999_999 }?.toInt()

    /** As imagens de cena (backdrop_path): lista de textos ou um texto solto. Número, objeto ou null = nenhuma. */
    fun cenas(e: JsonElement?): List<String> = when (e) {
        is JsonArray -> e.map { (texto(it) ?: "null").trim() }
        is JsonPrimitive -> if (e.isString) listOf(e.content.trim()) else emptyList()
        else -> emptyList()
    }.filter { M3u.urlAceita(it) }.distinct().take(Vod.MAX_CENAS)

    /** O opt(k)?.toString() do JSONObject: texto vale ele; número sai como o Android escreve (12.0 fica "12.0"). */
    fun id(e: JsonElement?): String? = when {
        e == null || e is JsonNull -> null
        e is JsonPrimitive && !e.isString && e.content != "true" && e.content != "false" ->
            e.content.toLongOrNull()?.toString() ?: e.content.toDoubleOrNull()?.toString() ?: e.content
        else -> texto(e)
    }

    /** Como optString: texto vale ele; número/booleano o que está escrito; objeto ou lista o JSON dele; null = null. */
    private fun texto(e: JsonElement): String? = when (e) {
        is JsonNull -> null
        is JsonPrimitive -> e.content
        else -> e.toString()
    }

    /** A raiz de uma resposta, se for um objeto JSON (o JSONObject(texto) de antes lançava). */
    fun raiz(texto: String): JsonObject? = runCatching { ApiJson.json.parseToJsonElement(texto) }.getOrNull() as? JsonObject

    fun info(e: JsonElement?): XtreamInfo? = TmdbJson.objeto(e, XtreamInfo.serializer())

    fun episodio(e: JsonElement?): XtreamEpisode? = TmdbJson.objeto(e, XtreamEpisode.serializer())
}
