package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONObject

/** Painel web: celulares pareados (chave de aparelho, lista, revogar). Saiu do PanelLive na fase 5 da refatoração G. */

// ---------------------------------------------------------------- celulares pareados (item 9, AparelhosPareados)

private const val PREFS_APARELHOS = "painel_aparelhos"   // fora do backup (BackupCompleto): restaurar não reabre acesso
private val travaAparelhos = Any()

private fun PainelWeb.aparelhos(): List<AparelhosPareados.Aparelho> =
    AparelhosPareados.ler(app.getSharedPreferences(PREFS_APARELHOS, android.content.Context.MODE_PRIVATE).getString("lista", null))

private fun PainelWeb.guardarAparelhos(l: List<AparelhosPareados.Aparelho>) {
    app.getSharedPreferences(PREFS_APARELHOS, android.content.Context.MODE_PRIVATE).edit().putString("lista", AparelhosPareados.texto(l)).apply()
}

/**
 * O app do celular, já dentro, pede a chave dele. Só pelo https (a chave nunca anda em texto aberto) e só com a sessão
 * elevada (revisor 26/11: quem só fotografou o QR da TV não ganha acesso para sempre; o PIN é digitado uma vez).
 */
internal fun PainelWeb.emitirAparelho(req: Requisicao, ip: String, https: Boolean): Resposta {
    if (!https) return erro(403, "só pelo https com o certificado da TV")
    val nome = corpoJson(req)?.optText("nome")
    val (chave, id, saiu) = synchronized(travaAparelhos) {
        val antes = aparelhos()
        val (lista, chave) = AparelhosPareados.emitir(antes, nome, System.currentTimeMillis())
        guardarAparelhos(lista)
        Triple(chave, lista.last().id, antes.filter { a -> lista.none { it.id == a.id } })
    }
    // Passou de MAX: o mais antigo sai de verdade (sessões e relay também) e fica no Registro (revisor 26/11).
    for (a in saiu) {
        sessoes.encerrarAparelho(a.id)
        br.paulo.tvlauncher.relay.RelayTv.esquecerDoAparelho(app, a.id)
        PainelArmazem.registrar(app, ip, "acesso revogado: ${a.nome}", "ok")
    }
    PainelArmazem.registrar(app, ip, "celular pareado: ${AparelhosPareados.nomeLimpo(nome)}", "ok")
    return json(200, JSONObject().put("chave", chave).put("id", id))
}

/** Chave de aparelho (cabeçalho X-Aparelho) -> sessão nova do dono, SEM elevação. Chave errada: 403 (256 bits). */
internal fun PainelWeb.entrarComAparelho(req: Requisicao, ip: String, https: Boolean): Resposta {
    if (!https) return erro(403, "só pelo https com o certificado da TV")
    if (!ligado() || !PainelArmazem.podeLigar(app)) return erro(503, "painel desligado")
    val a = synchronized(travaAparelhos) {
        val lista = aparelhos()
        val a = AparelhosPareados.conferir(lista, req.cabecalho("x-aparelho")) ?: return erro(403, "aparelho sem acesso: leia o QR da TV de novo")
        guardarAparelhos(AparelhosPareados.usado(lista, a.id, System.currentTimeMillis()))
        a
    }
    val token = sessoes.criar(elevada = false, aparelho = a.id)
    PainelArmazem.registrar(app, ip, "entrar pelo celular pareado (${a.nome})", "ok")
    return json(200, JSONObject().put("ok", true), cookieSessao(token))
}

internal fun PainelWeb.listarAparelhos(): Resposta = json(200, JSONObject().put("aparelhos", celularesComAcesso()))

/** Os celulares com acesso (os daqui e os de fora de casa), para o painel e para as Configurações da TV. */
internal fun PainelWeb.celularesComAcesso(): org.json.JSONArray {
    val fora = br.paulo.tvlauncher.relay.RelayTv.pareados(app).filterNot { it.tv }.map { AparelhosPareados.DeFora(it.id, it.nome, it.aparelho) }
    return AparelhosPareados.listaDoPainel(aparelhos(), fora)
}

/** O id (em "Celulares com acesso") do celular que mandou a chave de aparelho em X-Aparelho, ou null. Não marca uso. */
internal fun PainelWeb.aparelhoDoCabecalho(req: Requisicao): String? =
    AparelhosPareados.conferir(aparelhos(), req.cabecalho("x-aparelho"))?.id

/** PIN novo: nenhum celular pareado continua entrando sem ele (chaves de aparelho e celulares do relay). */
internal fun PainelWeb.revogarTodosAparelhos(manter: String? = null) {
    val ids = synchronized(travaAparelhos) { aparelhos().map { it.id }.also { guardarAparelhos(emptyList()) } }
    ids.forEach { sessoes.encerrarAparelho(it, exceto = manter) }   // quem trocou o PIN não cai da página
    val relay = br.paulo.tvlauncher.relay.RelayTv
    relay.pareados(app).filterNot { it.tv }.forEach { relay.esquecer(app, it.id) }
}

/** Revogar não tem volta para o celular (precisa ler o QR de novo). Pede o PIN (rota em PainelWeb). */
internal fun PainelWeb.revogarAparelho(req: Requisicao, ip: String): Resposta =
    if (revogarAcesso(corpoJson(req)?.optText("id").orEmpty(), ip)) json(200, JSONObject().put("ok", true))
    else erro(404, "esse aparelho já não tem acesso")

/** Tira o acesso do celular [id] (painel e TV). False = ele já não tinha. */
internal fun PainelWeb.revogarAcesso(id: String, ip: String): Boolean {
    // Celular só de fora de casa (linha "relay:<id>"): sai da lista do relay; as teclas dele param de valer na hora.
    if (id.startsWith(AparelhosPareados.PREFIXO_RELAY)) {
        val rid = id.removePrefix(AparelhosPareados.PREFIXO_RELAY)
        val nome = br.paulo.tvlauncher.relay.RelayTv.pareados(app).firstOrNull { it.id == rid && !it.tv }?.nome
        if (nome == null || !br.paulo.tvlauncher.relay.RelayTv.esquecer(app, rid)) return false
        PainelArmazem.registrar(app, ip, "acesso de fora de casa revogado: $nome", "ok")
        return true
    }
    val nome = synchronized(travaAparelhos) {
        val lista = aparelhos()
        val a = lista.firstOrNull { it.id == id } ?: return false
        guardarAparelhos(AparelhosPareados.revogar(lista, id))
        a.nome
    }
    sessoes.encerrarAparelho(id)
    br.paulo.tvlauncher.relay.RelayTv.esquecerDoAparelho(app, id)   // o mesmo celular também perde o acesso de fora
    PainelArmazem.registrar(app, ip, "acesso revogado: $nome", "ok")
    return true
}
