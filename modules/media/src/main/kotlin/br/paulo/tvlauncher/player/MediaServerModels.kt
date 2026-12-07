package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.TolerantList
import br.paulo.tvlauncher.weather.TolerantObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * As listas dos servidores de mídia da casa que lemos (Jellyfin/Emby e Plex), tipadas (refatoração G, 02/12/2026);
 * antes eram JSONObject campo a campo em [Jellyfin] e [Plex]. Mesmas regras dos [TmdbModels]: nenhum campo derruba a
 * leitura, objeto ou lista do tipo errado = ausente, item que não é objeto = pulado. Diferença de propósito: null num
 * campo de texto é vazio (o optString dava o texto "null", que virava título, sinopse ou até o id "null").
 * Golden: MediaServerJsonTest, contra o leitor antigo.
 */

// ---------------------------------------------------------------- Jellyfin / Emby

/** Um item de /Users/{id}/Items (ou /Views, /Items/Resume). */
@Serializable class JellyfinItem(
    @SerialName("Id") val id: TmText = null,
    @SerialName("Name") val name: TmText = null,
    @SerialName("Type") val type: TmText = null,
    @SerialName("MediaType") val mediaType: TmText = null,
    @SerialName("IsFolder") val isFolder: TmBool = null,
    @SerialName("Overview") val overview: TmText = null,
    @SerialName("SeriesName") val seriesName: TmText = null,
    @SerialName("ParentIndexNumber") val season: TmInt = null,
    @SerialName("IndexNumber") val index: TmInt = null,
    @SerialName("ProductionYear") val year: TmInt = null,
    /** Só importa se é um objeto com a chave "Primary" (o valor, a etiqueta da imagem, não é usado). */
    @SerialName("ImageTags") val imageTags: JsonElement? = null,
)

@Serializable class JellyfinItems(
    @SerialName("Items") @Serializable(with = JellyfinItemListSer::class) val items: List<JellyfinItem?>? = null,
    /** Quantos itens a pasta tem ao todo (a lista vem em páginas: MediaPaging). */
    @SerialName("TotalRecordCount") val total: TmInt = null,
)

object JellyfinItemListSer : TolerantList<JellyfinItem>(JellyfinItem.serializer())

/** A resposta da busca na rede (UDP 7359, "who is JellyfinServer?"). */
@Serializable class JellyfinDiscovery(@SerialName("Address") val address: TmText = null, @SerialName("Name") val name: TmText = null)

/** /System/Info/Public: o nome que o dono deu ao servidor. */
@Serializable class JellyfinPublicInfo(@SerialName("ServerName") val serverName: TmText = null)

@Serializable class JellyfinUser(@SerialName("Id") val id: TmText = null)

object JellyfinUserObj : TolerantObject<JellyfinUser>(JellyfinUser.serializer())

/** /Users/AuthenticateByName: o token e o id do usuário. */
@Serializable class JellyfinAuth(
    @SerialName("AccessToken") val accessToken: TmText = null,
    @SerialName("User") @Serializable(with = JellyfinUserObj::class) val user: JellyfinUser? = null,
)

/** /Users/{u}/Items/{id}?Fields=MediaSources: só as versões do arquivo (VersoesArquivo). */
@Serializable class JellyfinStream(
    @SerialName("Type") val type: TmText = null,
    @SerialName("Height") val height: TmInt = null,
    @SerialName("Codec") val codec: TmText = null,
)

@Serializable class JellyfinSource(
    @SerialName("Id") val id: TmText = null,
    @SerialName("Name") val name: TmText = null,
    @SerialName("Container") val container: TmText = null,
    @SerialName("Size") val size: TmLong = null,
    @SerialName("Bitrate") val bitrate: TmLong = null,   // bits por segundo
    @SerialName("MediaStreams") @Serializable(with = JellyfinStreamListSer::class) val streams: List<JellyfinStream?>? = null,
)

@Serializable class JellyfinSourcesItem(
    @SerialName("MediaSources") @Serializable(with = JellyfinSourceListSer::class) val sources: List<JellyfinSource?>? = null,
)

object JellyfinStreamListSer : TolerantList<JellyfinStream>(JellyfinStream.serializer())
object JellyfinSourceListSer : TolerantList<JellyfinSource>(JellyfinSource.serializer())

// ---------------------------------------------------------------- Plex

@Serializable class PlexPart(val key: TmText = null)

@Serializable class PlexMedia(
    @SerialName("Part") @Serializable(with = PlexPartListSer::class) val parts: List<PlexPart?>? = null,
    // Só para o texto da lista "Escolher a versão" (VersoesArquivo); nenhum derruba a leitura.
    val videoResolution: TmText = null,
    val height: TmInt = null,
    val bitrate: TmInt = null,   // kbps
    val container: TmText = null,
    val videoCodec: TmText = null,
)

/** Um item de MediaContainer.Metadata (filme, episódio, série, temporada, álbum, faixa, foto). */
@Serializable class PlexMetadata(
    val title: TmText = null,
    val type: TmText = null,
    val key: TmText = null,
    val ratingKey: TmText = null,
    val thumb: TmText = null,
    val summary: TmText = null,
    val grandparentTitle: TmText = null,
    val parentTitle: TmText = null,
    val parentIndex: TmInt = null,
    val index: TmInt = null,
    val year: TmInt = null,
    @SerialName("Media") @Serializable(with = PlexMediaListSer::class) val media: List<PlexMedia?>? = null,
)

/** Uma pasta: biblioteca em /library/sections ou pasta do disco num MediaContainer. */
@Serializable class PlexDirectory(val key: TmText = null, val title: TmText = null)

@Serializable class PlexContainer(
    @SerialName("Metadata") @Serializable(with = PlexMetadataListSer::class) val metadata: List<PlexMetadata?>? = null,
    @SerialName("Directory") @Serializable(with = PlexDirectoryListSer::class) val directories: List<PlexDirectory?>? = null,
    /** Quantos itens a pasta tem ao todo, quando a lista vem em páginas (X-Plex-Container-Start/Size; MediaPaging). */
    val totalSize: TmInt = null,
)

@Serializable class PlexRoot(@SerialName("MediaContainer") @Serializable(with = PlexContainerSer::class) val container: PlexContainer? = null)

/** Um endereço de um servidor em plex.tv/api/v2/resources. */
@Serializable class PlexConnection(
    val uri: TmText = null,
    val address: TmText = null,
    val port: TmInt = null,
    val local: TmBool = null,
    val relay: TmBool = null,
)

/** Um aparelho da conta em plex.tv/api/v2/resources (só os que "provides" server viram servidor). */
@Serializable class PlexResource(
    val name: TmText = null,
    val provides: TmText = null,
    val accessToken: TmText = null,
    val clientIdentifier: TmText = null,
    @Serializable(with = PlexConnectionListSer::class) val connections: List<PlexConnection?>? = null,
)

object PlexPartListSer : TolerantList<PlexPart>(PlexPart.serializer())
object PlexMediaListSer : TolerantList<PlexMedia>(PlexMedia.serializer())
object PlexMetadataListSer : TolerantList<PlexMetadata>(PlexMetadata.serializer())
object PlexDirectoryListSer : TolerantList<PlexDirectory>(PlexDirectory.serializer())
object PlexConnectionListSer : TolerantList<PlexConnection>(PlexConnection.serializer())
object PlexContainerSer : TolerantObject<PlexContainer>(PlexContainer.serializer())
