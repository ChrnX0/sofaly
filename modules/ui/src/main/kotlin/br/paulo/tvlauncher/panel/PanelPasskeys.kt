package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.mcp.ChaveAcesso
import org.json.JSONArray
import org.json.JSONObject

/** Painel web: a digital do celular (passkeys pelo https do Tailscale). Saiu do PanelLive na fase 5 da refatoração G. */

/** Só pelo https do Tailscale: é o único endereço com nome de domínio e certificado que o navegador aceita. */
internal fun PainelWeb.chaveDisponivel(host: String?): Boolean = ChecagensPainel.viaHttps(host, nomesHttps())

internal fun PainelWeb.chavesEstado(host: String?): JSONObject = JSONObject()
    .put("disponivel", chaveDisponivel(host))
    .put("endereco", nomesHttps().firstOrNull()?.let { "https://$it:${ChecagensPainel.PORTA_HTTPS}/" } ?: JSONObject.NULL)
    .put("chaves", JSONArray().apply {
        for (c in PainelArmazem.chaves(app)) put(JSONObject().put("id", c.id).put("nome", c.nome).put("criada", c.criada).put("usada", c.usadaEm))
    })

internal fun PainelWeb.cadastrarChave(req: Requisicao, token: String?, host: String?, ip: String): Resposta {
    if (!chaveDisponivel(host)) return erro(403, "a digital só funciona pelo endereço do Tailscale (https)")
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val desafio = o.optText("desafio")
    if (!desafiosChave.usar(desafio)) return erro(403, "o pedido venceu: tente de novo")
    val nova = try {
        ChaveAcesso.cadastrar(o.optText("id"), o.optText("chavePublica"), o.optInt("alg"), o.optText("authData"),
            o.optText("clientData"), desafio, ChaveAcesso.rpId(host!!), ChaveAcesso.origem(host), o.optText("nome"), System.currentTimeMillis())
    } catch (e: ChaveAcesso.Recusa) {
        PainelArmazem.registrar(app, ip, "cadastrar digital", "recusado: ${e.message}")
        return erro(400, "o celular mandou uma chave que a TV não aceita (${e.message})")
    }
    val lista = PainelArmazem.chaves(app).filter { it.id != nova.id }
    if (lista.size >= ChaveAcesso.MAX_CHAVES) return erro(409, "já tem ${ChaveAcesso.MAX_CHAVES} digitais: apague uma antes")
    PainelArmazem.gravarChaves(app, lista + nova)
    PainelArmazem.registrar(app, ip, "cadastrar digital \"${nova.nome}\"", "ok")
    return json(200, chavesEstado(host))
}

internal fun PainelWeb.apagarChave(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val id = corpoJson(req)?.optText("id").orEmpty()
    val lista = PainelArmazem.chaves(app)
    val sai = lista.firstOrNull { it.id == id } ?: return erro(404, "essa digital não existe")
    PainelArmazem.gravarChaves(app, lista - sai)
    PainelArmazem.registrar(app, ip, "apagar digital \"${sai.nome}\"", "ok")
    return json(200, chavesEstado(req.cabecalho("host")))
}

/** Entrar com a digital: sessão SEM elevação, como a do QR (o que não tem volta ainda pede o PIN). */
internal fun PainelWeb.entrarComChave(req: Requisicao, host: String?, ip: String): Resposta {
    if (!ligado() || !PainelArmazem.podeLigar(app)) return erro(503, "painel desligado")
    if (!chaveDisponivel(host)) return erro(403, "a digital só funciona pelo endereço do Tailscale (https)")
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val desafio = o.optText("desafio")
    if (!desafiosChave.usar(desafio)) return erro(403, "o pedido venceu: tente de novo")
    val lista = PainelArmazem.chaves(app)
    val chave = lista.firstOrNull { it.id == o.optText("id") }
        ?: return erro(403, "esta digital não está cadastrada nesta TV: entre com o PIN e cadastre de novo")
    val contador = try {
        ChaveAcesso.conferirEntrada(chave, o.optText("authData"), o.optText("clientData"), o.optText("assinatura"), desafio, ChaveAcesso.rpId(host!!), ChaveAcesso.origem(host))
    } catch (e: ChaveAcesso.Recusa) {
        PainelArmazem.registrar(app, ip, "entrar com a digital \"${chave.nome}\"", "recusado: ${e.message}")
        return erro(403, "a digital não confere: entre com o PIN")
    }
    PainelArmazem.gravarChaves(app, lista.map { if (it.id == chave.id) it.copy(contador = contador, usadaEm = System.currentTimeMillis()) else it })
    val token = sessoes.criar(elevada = false)
    PainelArmazem.registrar(app, ip, "entrar com a digital \"${chave.nome}\"", "ok")
    return json(200, JSONObject().put("ok", true), cookieSessao(token))
}
