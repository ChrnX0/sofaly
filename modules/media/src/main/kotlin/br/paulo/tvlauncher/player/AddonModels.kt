package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantObject
import br.paulo.tvlauncher.weather.TolerantStringList
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * As respostas dos add-ons do Stremio que [AddonsProtocolo] lê (manifesto, catálogo, ficha, fontes, legendas), tipadas
 * (refatoração G, 02/12/2026); antes eram JSONObject campo a campo. Add-ons de terceiros não seguem um formato só, então
 * tudo é tolerante como no TMDB ([TmdbModels]): campo do tipo errado = ausente, item de lista que não é objeto = pulado.
 * Ficam crus ([JsonElement]) só os campos em que o tipo decide algo: `resources` (texto ou objeto) e os cabeçalhos
 * pedidos (mapa livre). Diferença de propósito: null num campo de texto é vazio (o optString do Android dava "null":
 * add-on com id "null", tipo "null" na lista, ano "null", cabeçalho com valor "null"). Golden: AddonJsonTest.
 */
typealias TmTexts = @Serializable(with = TolerantStringList::class) List<String?>?

@Serializable class AddonHints(
    val p2p: TmBool = null,
    val adult: TmBool = null,
    val configurationRequired: TmBool = null,
    val bingeGroup: TmText = null,
    val filename: TmText = null,
    @Serializable(with = AddonProxyHeadersSer::class) val proxyHeaders: AddonProxyHeaders? = null,
)

/** `behaviorHints.proxyHeaders`: [request] é nome -> valor, livre. */
@Serializable class AddonProxyHeaders(val request: JsonElement? = null)

@Serializable class AddonResource(val name: TmText = null, val types: TmTexts = null, val idPrefixes: TmTexts = null)

@Serializable class AddonExtra(val name: TmText = null, val isRequired: TmBool = null, val options: TmTexts = null)

@Serializable class AddonCatalog(
    val type: TmText = null,
    val id: TmText = null,
    val name: TmText = null,
    @Serializable(with = AddonExtraListSer::class) val extra: List<AddonExtra?>? = null,
    val extraSupported: TmTexts = null,
    val extraRequired: TmTexts = null,
)

@Serializable class AddonManifest(
    val id: TmText = null,
    val name: TmText = null,
    val version: TmText = null,
    val description: TmText = null,
    val logo: TmText = null,
    val types: TmTexts = null,
    val idPrefixes: TmTexts = null,
    /** Cada item é o nome (texto) ou um objeto [AddonResource]; o resto é pulado. */
    val resources: JsonElement? = null,
    @Serializable(with = AddonCatalogListSer::class) val catalogs: List<AddonCatalog?>? = null,
    @Serializable(with = AddonHintsSer::class) val behaviorHints: AddonHints? = null,
)

@Serializable class AddonVideo(
    val id: TmText = null,
    val title: TmText = null,
    val name: TmText = null,
    val season: TmInt = null,
    val seasonNumber: TmInt = null,
    val episode: TmInt = null,
    val number: TmInt = null,
    val released: TmText = null,
    val overview: TmText = null,
    val thumbnail: TmText = null,
)

@Serializable class AddonMeta(
    val id: TmText = null,
    val type: TmText = null,
    val name: TmText = null,
    val poster: TmText = null,
    val background: TmText = null,
    val releaseInfo: TmText = null,
    /** Número ou texto, conforme o add-on: vale o que está escrito. */
    val year: TmText = null,
    val description: TmText = null,
    val imdbRating: TmText = null,
    val genres: TmTexts = null,
    val runtime: TmText = null,
    @Serializable(with = AddonVideoListSer::class) val videos: List<AddonVideo?>? = null,
)

@Serializable class AddonCatalogReply(@Serializable(with = AddonMetaListSer::class) val metas: List<AddonMeta?>? = null)

@Serializable class AddonMetaReply(@Serializable(with = AddonMetaSer::class) val meta: AddonMeta? = null)

@Serializable class AddonStream(
    val url: TmText = null,
    val name: TmText = null,
    val title: TmText = null,
    val description: TmText = null,
    @Serializable(with = AddonHintsSer::class) val behaviorHints: AddonHints? = null,
)

/** Fontes ficam cruas: um campo PRESENTE (até null) decide ([AddonsProtocolo.lerFontes]: infoHash/nzbUrl). */
@Serializable class AddonStreamsReply(val streams: JsonElement? = null)

@Serializable class AddonSubtitle(val url: TmText = null, val lang: TmText = null, val id: TmText = null)

@Serializable class AddonSubtitlesReply(@Serializable(with = AddonSubtitleListSer::class) val subtitles: List<AddonSubtitle?>? = null)

object AddonHintsSer : TolerantObject<AddonHints>(AddonHints.serializer())
object AddonProxyHeadersSer : TolerantObject<AddonProxyHeaders>(AddonProxyHeaders.serializer())
object AddonMetaSer : TolerantObject<AddonMeta>(AddonMeta.serializer())
object AddonExtraListSer : TolerantList<AddonExtra>(AddonExtra.serializer())
object AddonCatalogListSer : TolerantList<AddonCatalog>(AddonCatalog.serializer())
object AddonVideoListSer : TolerantList<AddonVideo>(AddonVideo.serializer())
object AddonMetaListSer : TolerantList<AddonMeta>(AddonMeta.serializer())
object AddonSubtitleListSer : TolerantList<AddonSubtitle>(AddonSubtitle.serializer())

object AddonJson {
    /** Um valor cru como texto, como o optString: null = null; texto = ele; número/booleano = o escrito; objeto = o JSON. */
    fun texto(e: JsonElement?): String? = when (e) {
        null, is JsonNull -> null
        is JsonPrimitive -> e.content
        else -> e.toString()
    }

    fun <T> objeto(e: JsonElement?, s: kotlinx.serialization.KSerializer<T>): T? = TmdbJson.objeto(e, s)

    fun eObjeto(e: JsonElement?): JsonObject? = e as? JsonObject
}
