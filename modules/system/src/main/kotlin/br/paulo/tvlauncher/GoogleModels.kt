package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.NuvemJson
import br.paulo.tvlauncher.player.TmBool
import br.paulo.tvlauncher.player.TmLong
import br.paulo.tvlauncher.player.TmText
import br.paulo.tvlauncher.weather.TolerantList
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * As respostas do Google que [LoginGoogle] e o DriveBackup leem (código de TV, token, userinfo e as pastas do Drive),
 * tipadas (refatoração G, 02/12/2026); antes eram JSONObject campo a campo. Mesmas regras tolerantes dos outros modelos
 * (campo do tipo errado = ausente). Diferenças de propósito: null num campo de texto conta como ausente (o optString do
 * Android dava "null": um e-mail "null", um token "null") e um código de TV sem device_code é recusado antes de abrir a
 * sessão (antes a sessão ficava aberta, sem ninguém perguntando ao Google). Golden: GoogleJsonTest, contra o leitor antigo.
 */
@Serializable class GoogleDeviceCode(
    @SerialName("user_code") val userCode: TmText = null,
    @SerialName("device_code") val deviceCode: TmText = null,
    @SerialName("verification_url") val verificationUrl: TmText = null,
    @SerialName("expires_in") val expiresIn: TmLong = null,
    val interval: TmLong = null,
)

/** Token OAuth do Google (login de TV e renovação) ou o [error] dele. */
@Serializable class GoogleToken(
    @SerialName("access_token") val accessToken: TmText = null,
    @SerialName("refresh_token") val refreshToken: TmText = null,
    val scope: TmText = null,
    val error: TmText = null,
)

/** openidconnect /v1/userinfo (escopos "email profile"). */
@Serializable class GoogleUserInfo(
    val email: TmText = null,
    @SerialName("email_verified") val emailVerified: TmBool = null,
    @SerialName("given_name") val givenName: TmText = null,
    val name: TmText = null,
    val picture: TmText = null,
)

/** Um arquivo/pasta do Drive v3 (fields=id,trashed ou files(id)). */
@Serializable class DriveFileRef(val id: TmText = null, val trashed: TmBool = null)

@Serializable class DriveFileList(@Serializable(DriveFileRefList::class) val files: List<DriveFileRef?>? = null)

object DriveFileRefList : TolerantList<DriveFileRef>(DriveFileRef.serializer())

object GoogleJson {
    /** O código de TV pedido ao Google, já com os limites de sempre (validade até 30 min, intervalo de 2 a 30 s). */
    class Codigo(val usuario: String, val pagina: String, val expiraEmS: Long, val aparelho: String, val intervaloS: Long)

    /** Lança IllegalStateException (texto já traduzido na TV, LoginGoogle.NA_TV) sem user_code ou device_code; JSONException se não é objeto. */
    fun codigo(texto: String): Codigo {
        val r = NuvemJson.ler(NuvemJson.raiz(texto), GoogleDeviceCode.serializer())
        return Codigo(
            r.userCode ?: throw IllegalStateException("o Google não respondeu agora; tente de novo"),
            r.verificationUrl ?: "https://www.google.com/device",
            (r.expiresIn ?: 900).coerceAtMost(1800),
            r.deviceCode ?: throw IllegalStateException("o Google não respondeu agora; tente de novo"),
            (r.interval ?: 5).coerceIn(2, 30),
        )
    }

    /** JSONException se não é objeto, como o JSONObject(texto) de antes. */
    fun token(texto: String): GoogleToken = NuvemJson.ler(NuvemJson.raiz(texto), GoogleToken.serializer())

    fun usuario(texto: String): GoogleUserInfo = NuvemJson.ler(NuvemJson.raiz(texto), GoogleUserInfo.serializer())

    /** fields=id,trashed: na lixeira? Resposta ilegível conta como lixeira (procura ou cria outra pasta), como antes. */
    fun naLixeira(texto: String): Boolean =
        runCatching { NuvemJson.ler(NuvemJson.raiz(texto), DriveFileRef.serializer()).trashed ?: false }.getOrDefault(true)

    /** O id do primeiro item de files (busca da pasta). Lança JSONException se não é objeto, como antes. */
    fun primeiroId(texto: String): String? =
        NuvemJson.ler(NuvemJson.raiz(texto), DriveFileList.serializer()).files?.firstOrNull()?.id

    /** O id do arquivo criado. Lança JSONException se não é objeto, como antes. */
    fun id(texto: String): String? = NuvemJson.ler(NuvemJson.raiz(texto), DriveFileRef.serializer()).id
}
