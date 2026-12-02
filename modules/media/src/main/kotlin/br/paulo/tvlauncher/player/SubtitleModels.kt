package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantLong
import br.paulo.tvlauncher.weather.TolerantObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * As respostas do OpenSubtitles que [LegendaExterna] lê (busca, download, login, erro), tipadas (refatoração G,
 * 02/12/2026); antes eram JSONObject campo a campo. Mesmas regras tolerantes do TMDB ([TmdbModels]). Diferença de
 * propósito: null num campo de texto é vazio (o optString do Android dava o texto "null": nome de arquivo "null",
 * idioma "null", token "null"). Golden: SubtitleJsonTest, contra o leitor antigo.
 */
typealias TmLong = @Serializable(with = TolerantLong::class) Long?

@Serializable class OsFile(@SerialName("file_id") val fileId: TmLong = null, @SerialName("file_name") val fileName: TmText = null)

@Serializable class OsAttributes(
    val release: TmText = null,
    val language: TmText = null,
    @SerialName("download_count") val downloadCount: TmInt = null,
    @SerialName("hearing_impaired") val hearingImpaired: TmBool = null,
    @SerialName("moviehash_match") val moviehashMatch: TmBool = null,
    @Serializable(with = OsFileListSer::class) val files: List<OsFile?>? = null,
)

@Serializable class OsItem(@Serializable(with = OsAttributesSer::class) val attributes: OsAttributes? = null)

@Serializable class OsSearch(@Serializable(with = OsItemListSer::class) val data: List<OsItem?>? = null)

/** O que vem de /download (link), /login (token) e de um erro (message). */
@Serializable class OsReply(val link: TmText = null, val token: TmText = null, val message: TmText = null)

object OsFileListSer : TolerantList<OsFile>(OsFile.serializer())
object OsItemListSer : TolerantList<OsItem>(OsItem.serializer())
object OsAttributesSer : TolerantObject<OsAttributes>(OsAttributes.serializer())
