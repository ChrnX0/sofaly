package br.paulo.tvlauncher.cast

import br.paulo.tvlauncher.optText
import org.json.JSONObject

/**
 * Textos do protocolo Cast v2 (canais de conexão, batimento, receptor e mídia) para o receptor padrão do Google.
 * Porquê/para quê/como: ver [CastWire]. O receptor padrão não exige registro nem custo; ele baixa a URL sozinho.
 * Liga com: [CastSession] (usa estes builders) e [CastCompat] (diz antes se a mídia vai tocar).
 */
object CastProtocol {
    const val SENDER = "sender-0"
    const val PLATFORM = "receiver-0"
    /** ID do receptor padrão (Default Media Receiver): li em castv2-client e go-cc, não na doc do Google. */
    const val DEFAULT_MEDIA_RECEIVER = "CC1AD845"

    const val NS_CONNECTION = "urn:x-cast:com.google.cast.tp.connection"
    const val NS_HEARTBEAT = "urn:x-cast:com.google.cast.tp.heartbeat"
    const val NS_RECEIVER = "urn:x-cast:com.google.cast.receiver"
    const val NS_MEDIA = "urn:x-cast:com.google.cast.media"
    const val NS_DEVICEAUTH = "urn:x-cast:com.google.cast.tp.deviceauth"

    fun connect(dest: String) = msg(dest, NS_CONNECTION, JSONObject().put("type", "CONNECT"))
    fun close(dest: String) = msg(dest, NS_CONNECTION, JSONObject().put("type", "CLOSE"))
    fun ping() = msg(PLATFORM, NS_HEARTBEAT, JSONObject().put("type", "PING"))
    fun pong() = msg(PLATFORM, NS_HEARTBEAT, JSONObject().put("type", "PONG"))
    fun launch(id: Int, appId: String = DEFAULT_MEDIA_RECEIVER) =
        msg(PLATFORM, NS_RECEIVER, JSONObject().put("type", "LAUNCH").put("appId", appId).put("requestId", id))
    fun stopApp(id: Int, sessionId: String) =
        msg(PLATFORM, NS_RECEIVER, JSONObject().put("type", "STOP").put("sessionId", sessionId).put("requestId", id))
    /** Volume do aparelho (0.0 a 1.0), mudo opcional. */
    fun setVolume(id: Int, level: Double?, muted: Boolean?): CastMessage {
        val v = JSONObject()
        if (level != null) v.put("level", level.coerceIn(0.0, 1.0))
        if (muted != null) v.put("muted", muted)
        return msg(PLATFORM, NS_RECEIVER, JSONObject().put("type", "SET_VOLUME").put("volume", v).put("requestId", id))
    }

    /** streamType: BUFFERED (filme/foto/podcast) ou LIVE (canal ao vivo, rádio). */
    fun load(
        id: Int, transport: String, url: String, contentType: String,
        live: Boolean = false, title: String? = null, imageUrl: String? = null,
        startSeconds: Double? = null, autoplay: Boolean = true,
        subtitle: CastSession.Subtitle? = null,
    ): CastMessage {
        val info = JSONObject().put("contentId", url).put("contentType", contentType)
            .put("streamType", if (live) "LIVE" else "BUFFERED")
        if (title != null || imageUrl != null) {
            val md = JSONObject().put("metadataType", 0)
            if (title != null) md.put("title", title)
            if (imageUrl != null) md.put("images", org.json.JSONArray().put(JSONObject().put("url", imageUrl)))
            info.put("metadata", md)
        }
        // Legenda externa: uma faixa de texto WebVTT, já ligada (activeTrackIds), para quem mandou o arquivo não ter de ligar na outra TV.
        if (subtitle != null) {
            val t = JSONObject().put("trackId", 1).put("type", "TEXT").put("subtype", "SUBTITLES")
                .put("trackContentId", subtitle.url).put("trackContentType", "text/vtt")
            t.put("name", subtitle.name ?: "Legenda")
            subtitle.language?.let { t.put("language", it) }
            info.put("tracks", org.json.JSONArray().put(t))
        }
        val m = JSONObject().put("type", "LOAD").put("media", info).put("autoplay", autoplay).put("requestId", id)
        if (subtitle != null) m.put("activeTrackIds", org.json.JSONArray().put(1))
        if (startSeconds != null) m.put("currentTime", startSeconds)
        return msg(transport, NS_MEDIA, m)
    }

    fun play(id: Int, transport: String, mediaSessionId: Long) = mediaCmd("PLAY", id, transport, mediaSessionId)
    fun pause(id: Int, transport: String, mediaSessionId: Long) = mediaCmd("PAUSE", id, transport, mediaSessionId)
    /** Para a mídia (sem sair do app): sai antes do STOP do app, para o áudio parar mesmo se o receptor demorar a fechar. */
    fun stopMedia(id: Int, transport: String, mediaSessionId: Long) = mediaCmd("STOP", id, transport, mediaSessionId)
    fun stop(id: Int, transport: String, mediaSessionId: Long) = mediaCmd("STOP", id, transport, mediaSessionId)
    fun seek(id: Int, transport: String, mediaSessionId: Long, seconds: Double) =
        msg(transport, NS_MEDIA, JSONObject().put("type", "SEEK").put("mediaSessionId", mediaSessionId)
            .put("currentTime", seconds.coerceAtLeast(0.0)).put("requestId", id))

    private fun mediaCmd(type: String, id: Int, transport: String, mediaSessionId: Long) =
        msg(transport, NS_MEDIA, JSONObject().put("type", type).put("mediaSessionId", mediaSessionId).put("requestId", id))

    private fun msg(dest: String, ns: String, json: JSONObject) = CastMessage(SENDER, dest, ns, json.toString())

    // ---- respostas do aparelho ----

    sealed class Incoming {
        object Ping : Incoming()
        object Pong : Incoming()
        object Closed : Incoming()
        /** App rodando no aparelho; [transportId] é o destino das mensagens de mídia. null = nenhum app. */
        data class Receiver(val appId: String?, val transportId: String?, val sessionId: String?,
                            val volume: Double?, val muted: Boolean?) : Incoming()
        data class Media(val mediaSessionId: Long, val state: String, val idleReason: String?,
                         val currentTime: Double?, val duration: Double?,
                         /** requestId do comando que originou esta resposta; 0/null = difusão (não é resposta a ninguém). */
                         val requestId: Int? = null, val contentId: String? = null) : Incoming()
        data class Failure(val kind: String, val requestId: Int?) : Incoming()
        object Other : Incoming()
    }

    fun parse(m: CastMessage): Incoming {
        val j = try { JSONObject(m.payload) } catch (e: Exception) { return Incoming.Other }
        return when (j.optText("type")) {
            "PING" -> Incoming.Ping
            "PONG" -> Incoming.Pong
            "CLOSE" -> Incoming.Closed
            "RECEIVER_STATUS" -> {
                val st = j.optJSONObject("status")
                val app = st?.optJSONArray("applications")?.optJSONObject(0)
                val vol = st?.optJSONObject("volume")
                Incoming.Receiver(
                    app?.optText("appId")?.ifEmpty { null },
                    app?.optText("transportId")?.ifEmpty { null },
                    app?.optText("sessionId")?.ifEmpty { null },
                    if (vol != null && vol.has("level")) vol.optDouble("level") else null,
                    if (vol != null && vol.has("muted")) vol.optBoolean("muted") else null,
                )
            }
            "MEDIA_STATUS" -> {
                val s = j.optJSONArray("status")?.optJSONObject(0) ?: return Incoming.Other
                val media = s.optJSONObject("media")
                Incoming.Media(
                    s.optLong("mediaSessionId"), s.optText("playerState", "IDLE"),
                    s.optText("idleReason").ifEmpty { null },
                    if (s.has("currentTime")) s.optDouble("currentTime") else null,
                    if (media != null && media.has("duration")) media.optDouble("duration") else null,
                    if (j.has("requestId")) j.optInt("requestId") else null,
                    media?.optText("contentId")?.ifEmpty { null },
                )
            }
            "LOAD_FAILED", "LOAD_CANCELLED", "INVALID_REQUEST", "INVALID_PLAYER_STATE", "LAUNCH_ERROR" ->
                Incoming.Failure(j.optText("type"), if (j.has("requestId")) j.optInt("requestId") else null)
            else -> Incoming.Other
        }
    }
}
