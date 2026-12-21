package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.relay.RelayCasas
import br.paulo.tvlauncher.relay.RelayHouses
import br.paulo.tvlauncher.relay.RelayTv
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: "Outras casas" (a mesma ligação da tela CasasActivity: um código de 8 letras, os 4 números conferidos
 * por telefone). Rotas /api/houses/… (nomes novos em inglês).
 *
 * Por quê: ligar a TV à de um parente (Assistir junto) só dava na TV, digitando o código com o controle. Para quê:
 * digitar ou ler o código no teclado do celular/PC. Como: usa o MESMO estado em memória do [RelayCasas]; o painel só
 * pergunta de tempos em tempos (a caixa postal do relay, como a tela da TV faz a cada 4 s) e mostra o que mudou.
 * Tudo que liga ou desliga uma casa pede o PIN: quem liga ganha o controle de play e pausa em quem assiste junto.
 */

/** O estado de agora. Enquanto há um pareamento aberto, busca a caixa postal (igual à tela da TV). */
internal fun PainelWeb.housesState(): Resposta {
    if (RelayCasas.emAndamento()) {
        runCatching { RelayTv.receber(app) { a, chegou -> RelayTv.tratar(app, a, chegou) } }
    }
    val o = JSONObject()
    o.put("houses", JSONArray().apply {
        RelayCasas.casas(app).forEach { put(JSONObject().put("id", it.id).put("name", it.nome)) }
    })
    val p = RelayCasas.pendente
    val f = RelayCasas.fim
    val c = RelayCasas.codigo
    when {
        p != null -> o.put("pending", JSONObject().put("name", p.pedido.nome).put("numbers", p.numeros)
            .put("kind", if (p.novo) "new" else if (p.devolver) "arrived" else "confirmed"))
        f != null -> { o.put("done", JSONObject().put("name", f.nome ?: "").put("numbers", f.numeros ?: "").put("error", f.erro)); RelayCasas.limpar() }
        c != null -> o.put("code", RelayHouses.mostrar(c))
        RelayCasas.emAndamento() -> o.put("waiting", true)
    }
    return json(200, o)
}

/** Mostrar um código para a outra casa digitar. Bloqueia (rede). */
internal fun PainelWeb.housesCode(token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val c = RelayCasas.abrirCodigo(app) ?: return erro(503, "O serviço da Sofaly não respondeu. Confira a internet.")
    PainelArmazem.registrar(app, ip, "Outras casas", "abriu um código")
    return json(200, JSONObject().put("code", RelayHouses.mostrar(c)))
}

/** Digitar o código que a outra TV mostra. */
internal fun PainelWeb.housesUse(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val texto = o.optText("code")
    if (RelayHouses.codigo(texto) == null) return erro(400, "Esse código não funcionou. Ele tem 8 letras e números e vale 10 minutos.")
    return when (RelayCasas.usarCodigo(app, texto)) {
        RelayCasas.Uso.OK -> { PainelArmazem.registrar(app, ip, "Outras casas", "usou um código"); json(200, JSONObject().put("waiting", true)) }
        RelayCasas.Uso.SEM_REDE -> erro(503, "O serviço da Sofaly não respondeu. Confira a internet.")
        RelayCasas.Uso.ERRADO -> erro(400, "Esse código não funcionou. Ele tem 8 letras e números e vale 10 minutos.")
    }
}

/** OK nos 4 números (os mesmos da outra casa): guarda a TV de lá. Bloqueia (rede). */
internal fun PainelWeb.housesConfirm(token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    if (RelayCasas.pendente == null) return erro(409, "Não deu certo. Confira a internet e tente com um código novo.")
    RelayCasas.confirmar(app)
    PainelArmazem.registrar(app, ip, "Outras casas", "confirmou uma ligação")
    return housesState()
}

/** Cancelar: os números não bateram, ou a pessoa desistiu. Sem PIN: cancelar só tira poder, nunca dá. */
internal fun PainelWeb.housesRefuse(ip: String): Resposta {
    RelayCasas.recusar()
    RelayCasas.limpar()
    PainelArmazem.registrar(app, ip, "Outras casas", "recusou uma ligação")
    return housesState()
}

/** Remover uma casa ligada. */
internal fun PainelWeb.housesRemove(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val id = corpoJson(req)?.optText("id").orEmpty()
    if (RelayCasas.casas(app).none { it.id == id }) return erro(404, "Não deu certo. Confira a internet e tente com um código novo.")
    RelayCasas.remover(app, id)
    PainelArmazem.registrar(app, ip, "Outras casas", "removeu uma casa")
    return housesState()
}
