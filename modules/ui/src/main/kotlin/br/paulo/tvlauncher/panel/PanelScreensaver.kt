package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.takeSafe
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.screensaver.FotosProtetor
import br.paulo.tvlauncher.screensaver.SleepingHome
import br.paulo.tvlauncher.screensaver.VideosProtetor
import br.paulo.tvlauncher.settings.SettingsHost
import org.json.JSONArray
import org.json.JSONObject

/** Painel web: fotos e vídeos do protetor de tela (pasta privada do launcher). Saiu do PainelWeb na refatoração G (02/12/2026). */

/**
 * Caça r25: com o padrão (a home que vai escurecendo, fundo do descanso "igual à home") o que se enviava pelo painel
 * nunca aparecia: só o descanso de tela com "Fotos e vídeos passando" mostra o palco. Enviar passa o fundo do descanso
 * para fotos e vídeos (como o "Usar estas fotos" da MidiaRedeActivity) e as listas dizem se a home escurece
 * ([SettingsHost.homeDims]), para o cartão explicar como trocar. O modo da home não muda sozinho: é escolha da casa.
 */
internal fun PainelWeb.modoDoProtetor(j: JSONObject): JSONObject = j.put("homeEscurece", SettingsHost.homeDims(app))

private fun PainelWeb.usarNoProtetor() = SleepingHome.setBackground(app, SleepingHome.BG_PHOTOS)

internal fun PainelWeb.fotosProtetor(): Resposta {
    return json(200, modoDoProtetor(JSONObject().put("fotos", org.json.JSONArray().apply {
        for (f in FotosProtetor.listar(app)) put(JSONObject().put("nome", f.name).put("tamanho", f.length()))
    }).put("limite", FotosProtetor.MAXIMO_FOTOS)))
}

internal fun PainelWeb.verFotoProtetor(req: Requisicao): Resposta {
    val f = FotosProtetor.arquivo(app, req.consulta["nome"] ?: "") ?: return erro(404, "essa foto não existe")
    val tipo = when (f.extension.lowercase()) { "png" -> "image/png"; "webp" -> "image/webp"; else -> "image/jpeg" }
    return Resposta(200, tipo, f.readBytes())
}

internal fun PainelWeb.enviarFotoProtetor(req: Requisicao, ip: String): Resposta {
    val nome = req.consulta["nome"] ?: ""
    val motivo = FotosProtetor.receber(app, nome, req.tamanho, req.fluxoCorpo())
    if (motivo == null) usarNoProtetor()
    PainelArmazem.registrar(app, ip, "enviar foto do protetor ${nome.takeSafe(80)}", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(400, motivo)
}

internal fun PainelWeb.apagarFotoProtetor(req: Requisicao, ip: String): Resposta {
    val nome = req.consulta["nome"] ?: ""
    val ok = FotosProtetor.apagar(app, nome)
    PainelArmazem.registrar(app, ip, "apagar foto do protetor ${nome.takeSafe(80)}", if (ok) "ok" else "não existe")
    return if (ok) json(200, JSONObject().put("ok", true)) else erro(404, "essa foto não existe")
}

internal fun PainelWeb.videosProtetor(): Resposta {
    return json(200, modoDoProtetor(JSONObject().put("videos", org.json.JSONArray().apply {
        for (f in VideosProtetor.listar(app)) put(JSONObject().put("nome", f.name).put("tamanho", f.length()))
    }).put("limite", VideosProtetor.MAXIMO_VIDEOS)))
}

internal fun PainelWeb.enviarVideoProtetor(req: Requisicao, ip: String): Resposta {
    val nome = req.consulta["nome"] ?: ""
    val motivo = VideosProtetor.receber(app, nome, req.tamanho, req.fluxoCorpo())
    if (motivo == null) usarNoProtetor()
    PainelArmazem.registrar(app, ip, "enviar vídeo do protetor ${nome.takeSafe(80)}", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(400, motivo)
}

internal fun PainelWeb.apagarVideoProtetor(req: Requisicao, ip: String): Resposta {
    val nome = req.consulta["nome"] ?: ""
    val ok = VideosProtetor.apagar(app, nome)
    PainelArmazem.registrar(app, ip, "apagar vídeo do protetor ${nome.takeSafe(80)}", if (ok) "ok" else "não existe")
    return if (ok) json(200, JSONObject().put("ok", true)) else erro(404, "esse vídeo não existe")
}
