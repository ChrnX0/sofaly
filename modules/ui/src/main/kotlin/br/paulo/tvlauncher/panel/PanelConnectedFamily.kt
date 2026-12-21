package br.paulo.tvlauncher.panel

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.family.FamiliaConectada
import br.paulo.tvlauncher.family.RecadoVideo
import br.paulo.tvlauncher.mcp.TunelTailscale
import br.paulo.tvlauncher.network.EntreTvs
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.settings.Planos
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: "Família conectada" (a mesma função da tela FamiliaConectadaActivity + lista de RecadoVideoActivity).
 * Rotas /api/family-link… (nomes novos em inglês). Porquê: hoje só dá para ligar, trocar, desligar o link, ajustar
 * validade, aceitar vídeos, gerir os vídeos recebidos e ligar as TVs da família pelo controle remoto na TV; compartilhar
 * o link no celular é muito mais direto. Todas as escritas pedem o PIN e respeitam os mesmos limites de plano da TV.
 */
object PanelConnectedFamily {
    private fun pin() = 403 to JSONObject().put("erro", "confirme o PIN").put("precisaPin", true)
    private fun err(code: Int, msg: String) = code to JSONObject().put("erro", msg)

    fun state(app: Context): JSONObject {
        val link = FamiliaConectada.link(app)
        val videos = RecadoVideo.lista(app)
        return JSONObject()
            .put("on", FamiliaConectada.ligado(app))
            .put("plan", Planos.permite(app, Planos.Recurso.FAMILIA_LINK))
            .put("videoPlan", Planos.permite(app, Planos.Recurso.RECADO_VIDEO))
            .put("tvsPlan", Planos.permite(app, Planos.Recurso.CONTINUAR_OUTRA_TV))
            .put("hasTunnel", TunelTailscale.nome(app) != null)
            .put("link", link ?: "")
            .put("expiryDays", FamiliaConectada.validadeDias(app))
            .put("expiryOptions", JSONArray(FamiliaConectada.Regras.VALIDADES))
            .put("acceptVideos", RecadoVideo.aceita(app))
            .put("tvs", EntreTvs.ligado(app))
            .put("videos", JSONArray().also { a ->
                videos.forEach { v ->
                    a.put(JSONObject()
                        .put("file", v.arquivo)
                        .put("from", v.quem)
                        .put("text", v.texto)
                        .put("when", v.quando)
                        .put("bytes", v.bytes)
                        .put("seen", v.visto))
                }
            })
    }

    fun qr(app: Context): ByteArray? = FamiliaConectada.link(app)?.let { QrCodigo.png(it) }

    fun toggle(app: Context, body: JSONObject?, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        if (!elevated) return pin()
        val o = body ?: return err(400, "JSON inválido")
        if (!o.has("on")) return err(400, "pedido inválido")
        val on = o.optBoolean("on")
        if (on) {
            if (!FamiliaConectada.ligado(app)) {
                if (!Planos.permite(app, Planos.Recurso.FAMILIA_LINK)) return err(403, "Disponível no plano Pro.")
                FamiliaConectada.novoLink(app)
            }
            PainelArmazem.registrar(app, ip, "família conectada", "ligar link")
        } else {
            FamiliaConectada.desligar(app)
            PainelArmazem.registrar(app, ip, "família conectada", "desligar link")
        }
        return 200 to state(app)
    }

    fun rotate(app: Context, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        if (!elevated) return pin()
        if (!FamiliaConectada.ligado(app) && !Planos.permite(app, Planos.Recurso.FAMILIA_LINK)) {
            return err(403, "Disponível no plano Pro.")
        }
        FamiliaConectada.novoLink(app)
        PainelArmazem.registrar(app, ip, "família conectada", "trocar link")
        return 200 to state(app)
    }

    fun expiry(app: Context, body: JSONObject?, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        if (!elevated) return pin()
        val o = body ?: return err(400, "JSON inválido")
        val days = o.optInt("days", -1)
        if (days !in FamiliaConectada.Regras.VALIDADES) return err(400, "validade inválida")
        FamiliaConectada.definirValidade(app, days)
        PainelArmazem.registrar(app, ip, "família conectada", "validade: $days")
        return 200 to state(app)
    }

    fun acceptVideos(app: Context, body: JSONObject?, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        if (!elevated) return pin()
        val o = body ?: return err(400, "JSON inválido")
        if (!o.has("accept")) return err(400, "pedido inválido")
        val accept = o.optBoolean("accept")
        if (accept && !RecadoVideo.aceita(app) && !Planos.permite(app, Planos.Recurso.RECADO_VIDEO)) {
            return err(403, "Disponível no plano Pro.")
        }
        RecadoVideo.definirAceita(app, accept)
        PainelArmazem.registrar(app, ip, "família conectada", if (accept) "aceitar vídeos" else "recusar vídeos")
        return 200 to state(app)
    }

    fun playVideo(app: Context, body: JSONObject?, ip: String): Pair<Int, JSONObject> {
        val o = body ?: return err(400, "JSON inválido")
        val file = o.optText("file").trim()
        if (!RecadoVideo.Regras.nomeValido(file) || RecadoVideo.lista(app).none { it.arquivo == file }) {
            return err(404, "vídeo não encontrado")
        }
        runCatching {
            app.startActivity(TvScreens.intent(app, TvScreens.VIDEO_MESSAGE)
                .putExtra(TvScreens.VIDEO_MESSAGE_EXTRA_FILE, file)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { return err(500, "não deu para abrir na TV") }
        PainelArmazem.registrar(app, ip, "família conectada", "abrir vídeo")
        return 200 to state(app)
    }

    fun deleteVideo(app: Context, body: JSONObject?, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        if (!elevated) return pin()
        val o = body ?: return err(400, "JSON inválido")
        val file = o.optText("file").trim()
        if (!RecadoVideo.Regras.nomeValido(file) || RecadoVideo.lista(app).none { it.arquivo == file }) {
            return err(404, "vídeo não encontrado")
        }
        RecadoVideo.apagar(app, file)
        PainelArmazem.registrar(app, ip, "família conectada", "apagar vídeo")
        return 200 to state(app)
    }

    fun setTvs(app: Context, body: JSONObject?, elevated: Boolean, ip: String): Pair<Int, JSONObject> {
        if (!elevated) return pin()
        val o = body ?: return err(400, "JSON inválido")
        if (!o.has("on")) return err(400, "pedido inválido")
        val on = o.optBoolean("on")
        if (on && !EntreTvs.ligado(app) && !Planos.permite(app, Planos.Recurso.CONTINUAR_OUTRA_TV)) {
            return err(403, "Disponível no plano Pro.")
        }
        EntreTvs.definir(app, on)
        PainelArmazem.registrar(app, ip, "família conectada", if (on) "ligar TVs da família" else "desligar TVs da família")
        return 200 to state(app)
    }
}

internal fun PainelWeb.familyLinkQr(): Resposta {
    val png = PanelConnectedFamily.qr(app) ?: return erro(404, "link da família desligado ou sem endereço")
    return Resposta(200, "image/png", png, mapOf("Cache-Control" to "no-store"))
}
