package br.paulo.tvlauncher.player

import br.paulo.tvlauncher.weather.TolerantObject
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * As respostas de login e de conta que [ServicosFilmes] lê (Trakt, Simkl e MDBList), tipadas (refatoração G,
 * 02/12/2026); antes eram JSONObject campo a campo. Mesmas regras tolerantes do TMDB ([TmdbModels]). Diferença de
 * propósito: null num campo de texto conta como ausente (o optString/getString do Android davam o texto "null": um
 * token "null", um código "null" ou o nome de conta "null"). Golden: ServiceAuthJsonTest, contra o leitor antigo.
 */
@Serializable class DeviceCodeReply(
    @SerialName("user_code") val userCode: TmText = null,
    @SerialName("device_code") val deviceCode: TmText = null,
    @SerialName("verification_url") val verificationUrl: TmText = null,          // Trakt
    @SerialName("verification_uri") val verificationUri: TmText = null,          // Simkl (RFC 8628)
    @SerialName("verification_uri_complete") val verificationUriComplete: TmText = null,
    @SerialName("expires_in") val expiresIn: TmInt = null,
    val interval: TmInt = null,
)

/** Token OAuth (Trakt e Simkl) ou, numa recusa do Simkl, só o [error]. */
@Serializable class TokenReply(
    @SerialName("access_token") val accessToken: TmText = null,
    @SerialName("refresh_token") val refreshToken: TmText = null,
    @SerialName("expires_in") val expiresIn: TmLong = null,
    @SerialName("created_at") val createdAt: TmLong = null,
    val error: TmText = null,
)

@Serializable class AccountUser(val username: TmText = null, val name: TmText = null)

object AccountUserObj : TolerantObject<AccountUser>(AccountUser.serializer())

/** users/settings (Trakt, Simkl: o nome em [user]) e /user do MDBList (o nome na raiz, com nomes variados). */
@Serializable class AccountReply(
    @Serializable(AccountUserObj::class) val user: AccountUser? = null,
    val name: TmText = null,
    val username: TmText = null,
    @SerialName("user_name") val userName: TmText = null,
)
