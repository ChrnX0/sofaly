package br.paulo.tvlauncher.backup

import br.paulo.tvlauncher.player.TmBool
import br.paulo.tvlauncher.player.TmInt
import br.paulo.tvlauncher.player.TmLong
import br.paulo.tvlauncher.player.TmText
import br.paulo.tvlauncher.weather.ApiJson
import br.paulo.tvlauncher.weather.TolerantObject
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.json.JSONException

/**
 * As respostas das nuvens que [Nuvem] lê (OneDrive pelo Graph, Dropbox, Box e Google Drive: listas de pasta, link de
 * arquivo, tokens e código de aparelho), tipadas (refatoração G, 02/12/2026); antes eram JSONObject campo a campo. Mesmas
 * regras tolerantes dos outros modelos (campo do tipo errado = ausente, item que não é objeto = pulado). Diferença de
 * propósito: null num campo de texto conta como ausente (o optString do Android dava o texto "null": um token de
 * renovação "null", um cursor "null", um id de item "null"). Golden: NuvemJsonTest, contra o leitor antigo.
 */

/** Um item de pasta: Graph (name, size; "folder" presente = pasta), Dropbox (.tag) e Box (id, type). */
@Serializable class NuvemItem(
    val id: TmText = null,
    val name: TmText = null,
    val size: TmLong = null,
    @SerialName(".tag") val tag: TmText = null,
    val type: TmText = null,
)

/** Um item do Google Drive: o tamanho vem como texto ("1048576") e é lido como texto, como o optString de antes. */
@Serializable class DriveItem(val id: TmText = null, val name: TmText = null, val mimeType: TmText = null, val size: TmText = null)

/** O topo das respostas: lista em value (Graph), entries (Dropbox, Box) ou files (Drive), e o caminho da próxima página. */
@Serializable class NuvemLista(
    @SerialName("@odata.nextLink") val nextLink: TmText = null,
    val cursor: TmText = null,
    @SerialName("has_more") val hasMore: TmBool = null,
    @SerialName("total_count") val totalCount: TmInt = null,
    val nextPageToken: TmText = null,
)

/** Um arquivo pedido para tocar: o Graph manda o link em @microsoft.graph.downloadUrl; o Dropbox, em link + metadata.size. */
@Serializable class NuvemArquivo(
    @SerialName("@microsoft.graph.downloadUrl") val downloadUrl: TmText = null,
    val link: TmText = null,
    val size: TmLong = null,
    @Serializable(with = NuvemMetadataObj::class) val metadata: NuvemMetadata? = null,
)

@Serializable class NuvemMetadata(val size: TmLong = null)

object NuvemMetadataObj : TolerantObject<NuvemMetadata>(NuvemMetadata.serializer())

/** Token OAuth (ou o erro dele). */
@Serializable class NuvemToken(
    @SerialName("access_token") val accessToken: TmText = null,
    @SerialName("refresh_token") val refreshToken: TmText = null,
    @SerialName("expires_in") val expiresIn: TmLong = null,
    val error: TmText = null,
)

/** O código de aparelho da Microsoft (fluxo de login pela TV). */
@Serializable class NuvemCodigo(
    @SerialName("device_code") val deviceCode: TmText = null,
    @SerialName("user_code") val userCode: TmText = null,
    @SerialName("verification_uri") val verificationUri: TmText = null,
    @SerialName("expires_in") val expiresIn: TmInt = null,
    val interval: TmInt = null,
    val error: TmText = null,
)

object NuvemJson {
    /** A raiz como objeto; texto que não é objeto JSON lança JSONException, como o JSONObject(texto) de antes. */
    fun raiz(texto: String): JsonObject =
        runCatching { ApiJson.json.parseToJsonElement(texto) }.getOrNull() as? JsonObject ?: throw JSONException("resposta não é um objeto JSON")

    fun <T : Any> ler(o: JsonObject, s: KSerializer<T>): T = ApiJson.json.decodeFromJsonElement(s, o)

    /** Os itens de [campo] (lista; o que não é objeto fica de fora), cada um com o objeto cru (para ver se uma chave está presente). */
    fun <T : Any> itens(o: JsonObject, campo: String, s: KSerializer<T>): List<Pair<JsonObject, T>> =
        (o[campo] as? JsonArray).orEmpty().mapNotNull { e -> (e as? JsonObject)?.let { it to ler(it, s) } }
}
