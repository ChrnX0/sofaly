package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONObject

/** Painel web: emprestar o shell e o Device Owner a um app (PIN para dar, não para tirar) e parear o celular para usar de fora de casa. Saiu do PainelWeb na refatoração G (02/12/2026). */

internal fun PainelWeb.emprestarShell(req: Requisicao, token: String?, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val pacote = o.optText("pacote")
    val permitir = o.optText("acao") == "permitir"
    if (permitir && !sessoes.elevada(token)) return precisaPin()
    val motivo = PanelHost.setShellLending(app, pacote, permitir)
    PainelArmazem.registrar(app, ip, "Shizuku ${if (permitir) "permitir" else "revogar"} ${pacote.take(80)}", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.emprestarDono(req: Requisicao, token: String?, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val pacote = o.optText("pacote")
    val acao = o.optText("acao")
    if (acao == "total" && !sessoes.elevada(token)) return precisaPin()
    val motivo = PanelHost.setOwnerLending(app, pacote, acao)
    PainelArmazem.registrar(app, ip, "Dono emprestado ${acao.take(10)} ${pacote.take(80)}", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.parearRelay(req: Requisicao, token: String?, ip: String): Resposta {
    // Acesso de fora é permanente: só com o PIN. A chave de aparelho (X-Aparelho) já prova o PIN (emitir pede
    // sessão elevada); sem ela, a sessão tem que estar elevada (quem só leu o QR não ganha acesso de fora).
    val aparelho = aparelhoDoCabecalho(req)
    if (aparelho == null && !sessoes.elevada(token)) return precisaPin()
    val r = br.paulo.tvlauncher.relay.RelayTv.parearPeloPainel(app, corpoJson(req), aparelho) ?: return erro(400, "chaves inválidas")
    PainelArmazem.registrar(app, ip, "celular pareado para usar de fora de casa", "ok")
    return json(200, r)
}
