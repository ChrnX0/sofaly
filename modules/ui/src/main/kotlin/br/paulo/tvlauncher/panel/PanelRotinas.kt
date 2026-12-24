package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: criar, ligar/desligar e apagar as Rotinas da TV (a mesma função da tela RotinasActivity e da ferramenta
 * "rotinas" do MCP). Rotas /api/routines… (nomes novos em inglês). Porquê: hoje só dá para mexer nelas com o controle
 * remoto, digitando hora por hora. Escrever mexe no que a TV faz sozinha (ligar, abrir, desligar), então pede o PIN.
 * A regra de validar é a da TV: "abrir" precisa de um app, "cena" precisa de uma cena que existe; "ocioso" só vale
 * em "desligar" e só nos valores de [Rotinas.OCIOSO_OPCOES].
 */

private fun rotinaJson(r: Rotinas.Rotina, agora: Long): JSONObject = JSONObject()
    .put("id", r.id)
    .put("hora", "%02d:%02d".format(java.util.Locale.ROOT, r.hora, r.minuto))
    .put("dias", r.dias)   // máscara: bit 0 = domingo ... bit 6 = sábado; 0 = uma vez só
    .put("acao", r.acao.name.lowercase())
    .put("pacote", r.pacote)
    .put("ocioso", r.ocioso)
    .put("cena", r.cena)
    .put("ativa", r.ativa)
    .put("proxima", Rotinas.proximaVez(r, agora) ?: JSONObject.NULL)

internal fun PainelWeb.rotinasEstado(): JSONObject {
    val agora = System.currentTimeMillis()
    return JSONObject()
        .put("rotinas", JSONArray().also { a -> Rotinas.listar(app).sortedWith(compareBy({ it.hora }, { it.minuto }, { it.id })).forEach {
            a.put(rotinaJson(it, agora).put("app", Rotinas.rotuloApp(app, it.pacote) ?: ""))
        } })
        .put("cenas", JSONArray().also { a -> Cenas.lista(app).forEach { a.put(it.nome) } })
        .put("ociosoOpcoes", JSONArray(Rotinas.OCIOSO_OPCOES))
}

/** {"id":0,"hora":"07:30","dias":62,"acao":"ligar|abrir|desligar|cena","pacote":"","cena":"","ocioso":0,"ativa":true}; id 0 ou ausente = nova. Só {"id","ativa"} = liga ou desliga. */
internal fun PainelWeb.rotinasSalvar(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val id = o.optInt("id", 0)
    val guardada = if (id != 0) Rotinas.listar(app).firstOrNull { it.id == id } ?: return erro(404, "rotina não existe") else null
    // A chave da lista manda só {"id","ativa"}: hora, dias e ação ficam como estão na TV (mudadas no controle com o painel aberto).
    if (guardada != null && o.has("ativa") && !o.has("hora")) {
        val salva = Rotinas.salvar(app, guardada.copy(ativa = o.optBoolean("ativa", guardada.ativa)))
        PainelArmazem.registrar(app, ip, "rotinas: salvar", Rotinas.descricao(app, salva))
        return json(200, rotinasEstado())
    }
    val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(o.optText("hora").trim()) ?: return erro(400, "hora inválida: use HH:MM")
    val h = m.groupValues[1].toInt(); val min = m.groupValues[2].toInt()
    if (h !in 0..23 || min !in 0..59) return erro(400, "hora inválida: use HH:MM")
    val dias = o.optInt("dias", 0)
    if (dias !in 0..0b1111111) return erro(400, "dias inválidos")
    val acao = when (o.optText("acao")) {
        "ligar" -> Rotinas.Acao.LIGAR; "abrir" -> Rotinas.Acao.ABRIR; "desligar" -> Rotinas.Acao.DESLIGAR; "cena" -> Rotinas.Acao.CENA
        else -> return erro(400, "ação inválida")
    }
    val pacote = o.optText("pacote").trim()
    if (acao == Rotinas.Acao.ABRIR && !ChecagensPainel.pacoteValido(pacote)) return erro(400, "Escolha o app que a rotina abre.")
    val cena = o.optText("cena").trim()
    if (acao == Rotinas.Acao.CENA && Cenas.lista(app).none { it.nome == cena }) return erro(400, "Escolha uma cena que existe.")
    val ocioso = o.optInt("ocioso", 0).let { v -> Rotinas.OCIOSO_OPCOES.minByOrNull { kotlin.math.abs(it - v) } ?: 0 }
    val nova = Rotinas.salvar(app, Rotinas.Rotina(id, h, min, dias, acao,
        if (acao == Rotinas.Acao.ABRIR) pacote else "", if (acao == Rotinas.Acao.DESLIGAR) ocioso else 0,
        o.optBoolean("ativa", true), if (acao == Rotinas.Acao.CENA) cena else ""))
    PainelArmazem.registrar(app, ip, "rotinas: salvar", Rotinas.descricao(app, nova))
    return json(200, rotinasEstado())
}

/** {"id":3}: apaga a rotina. */
internal fun PainelWeb.rotinasApagar(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val id = (corpoJson(req) ?: return erro(400, "JSON inválido")).optInt("id", -1)
    val alvo = Rotinas.listar(app).firstOrNull { it.id == id } ?: return erro(404, "rotina não existe")
    Rotinas.apagar(app, id)
    PainelArmazem.registrar(app, ip, "rotinas: apagar", Rotinas.descricao(app, alvo))
    return json(200, rotinasEstado())
}
