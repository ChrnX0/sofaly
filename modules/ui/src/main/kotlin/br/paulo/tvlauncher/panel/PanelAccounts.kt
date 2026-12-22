package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.LoginGoogle
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.family.FotoPerfil
import br.paulo.tvlauncher.family.LocalProfileCleanup
import br.paulo.tvlauncher.family.LocalProfileStore
import br.paulo.tvlauncher.family.LocalProfiles
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilCriancaTv
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.ServicosContas
import br.paulo.tvlauncher.player.ServicosFilmes
import br.paulo.tvlauncher.settings.Extras
import org.json.JSONArray
import org.json.JSONObject

/** Painel web: as contas da TV ao vivo e os perfis locais. Saíram do PainelWeb na refatoração G (02/12/2026). */

internal fun PainelWeb.tvContas(): JSONObject {
    val lista = JSONArray()
    for (f in PlayerArmazem.fontes(app)) lista.put(JSONObject().put("id", f.id).put("nome", f.nome).put("tipo", f.tipo)
        .put("servidor", f.servidorVisivel).put("temGuia", f.guia.isNotEmpty()).put("temGuiaExtra", f.guiaExtra.isNotEmpty()).put("reservas", f.reservas.size)
        .put("agendados", runCatching { br.paulo.tvlauncher.player.schedulesLostWith(app, f.id) }.getOrDefault(0)))
    // "existe": false na versão da Play enxuta (PlayPolicy.Power.LIVE_TV_LISTS): o painel esconde a seção.
    return JSONObject().put("contas", lista).put("maximo", 8)
        .put("existe", PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY))
}

internal fun PainelWeb.tvAdicionar(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val r = PlayerArmazem.adicionar(app, o.optText("nome"), o.optText("tipo"), o.optText("endereco"),
        o.optText("usuario"), o.optText("senha"), o.optText("guia"), o.optText("reservas").take(600), o.optText("guiaExtra"))
    val f = r.getOrElse {
        PainelArmazem.registrar(app, ip, "TV: cadastrar conta", "recusada")
        return erro(400, it.message ?: "dados inválidos")
    }
    // No registro vai só o servidor visível (sem usuário, senha nem caminho do link).
    PainelArmazem.registrar(app, ip, "TV: cadastrar conta ${f.nome} (${f.servidorVisivel})", "ok")
    return json(200, JSONObject().put("ok", true).put("id", f.id))
}

/**
 * Cria um perfil local (pessoa sem conta Google) pelo painel, com as travas da TV (PanelProfiles.pedidoCriarPerfil):
 * modo visita não cria; perfil de criança ativo ou a HOME trancada (chave PIN_HOME) pedem o PIN de novo. O nome
 * passa pelo Perfil.limparNome; o id sai do LocalProfileStore (nunca do navegador).
 */
internal fun PainelWeb.perfilCriar(req: Requisicao, token: String?, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val gate = LocalProfiles.createGate(
        visita = ModoVisita.ativo(app),
        criancaAtiva = PerfilCriancaTv.eCrianca(app, Perfil.ativa(app)),
        homeTrancada = Extras.ligado(app, Extras.Chave.PIN_HOME),
        temPin = PainelArmazem.temPin(app))
    val pedido = PanelProfiles.pedidoCriarPerfil(Perfil.limparNome(o.optText("nome")), gate, sessoes.elevada(token),
        Perfil.contas(app).size, LocalProfileStore.list(app).size)
    val nome = when (pedido) {
        is PanelProfiles.PedidoPerfil.Ok -> pedido.valor
        is PanelProfiles.PedidoPerfil.Recusa -> return erro(pedido.codigo, pedido.motivo)
        PanelProfiles.PedidoPerfil.PrecisaPin -> return precisaPin()
    }
    val id = LocalProfileStore.add(app, nome) ?: return erro(500, "não consegui criar o perfil")
    PainelArmazem.registrar(app, ip, "criar perfil", "ok")   // sem o nome no registro
    return json(200, JSONObject().put("ok", true).put("conta", id).put("nome", Perfil.nome(app, id)))
}

/**
 * Apaga um perfil local pelo painel: sessão elevada (o PIN de novo, como o [tvApagar]) e só id local desta TV
 * (PanelProfiles.pedidoApagarPerfil; conta Google nunca). O resto é o mesmo apagar da TV (LocalProfileCleanup: acerta
 * o perfil ativo e o modo criança, tira do registro e limpa os dados do perfil fora da tela).
 */
internal fun PainelWeb.perfilApagar(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val id = when (val pedido = PanelProfiles.pedidoApagarPerfil(o.optText("conta"), Perfil.perfis(app), elevada = true)) {
        is PanelProfiles.PedidoPerfil.Ok -> pedido.valor
        is PanelProfiles.PedidoPerfil.Recusa -> return erro(pedido.codigo, pedido.motivo)
        PanelProfiles.PedidoPerfil.PrecisaPin -> return precisaPin()
    }
    if (!LocalProfileCleanup.run(app, id)) return erro(500, "não consegui apagar o perfil")
    PainelArmazem.registrar(app, ip, "apagar perfil", "ok")
    return json(200, JSONObject().put("ok", true))
}

internal fun PainelWeb.tvApagar(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val id = o.optText("id")
    val nome = PlayerArmazem.fontes(app).firstOrNull { it.id == id }?.nome ?: return erro(404, "conta não encontrada")
    if (!PlayerArmazem.apagar(app, id)) return erro(500, "não consegui apagar")
    PainelArmazem.registrar(app, ip, "TV: apagar conta $nome", "ok")
    return json(200, JSONObject().put("ok", true))
}

/** Baixa de novo a lista (e o guia) de todas as contas e conta o que veio: é o teste de que a conta funciona. */
internal fun PainelWeb.tvCarregar(ip: String): Resposta {
    val inicio = System.currentTimeMillis()
    val porConta = JSONArray()
    for (f in PlayerArmazem.fontes(app)) {
        porConta.put(JSONObject().put("id", f.id).put("canais", PlayerCarga.canaisDaFonte(app, f, forcar = true).size))
    }
    val canais = PlayerCarga.canais(app)
    val guia = PlayerCarga.guia(app, canais, forcar = true)
    // Uma consulta só ao guia (quais canais têm programa agora) e solta o banco logo: antes era uma consulta por canal.
    val comGuia = guia.comProgramaAgora(System.currentTimeMillis()).let { no -> canais.count { it.guiaId in no } }.also { guia.fechar() }
    PainelArmazem.registrar(app, ip, "TV: recarregar contas", "ok")
    return json(200, JSONObject().put("contas", porConta).put("canais", canais.size).put("comGuia", comGuia)
        .put("ms", System.currentTimeMillis() - inicio))
}

internal fun PainelWeb.servicosMudar(req: Requisicao, token: String?, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    return when (val r = PainelServicos.agir(app, o, sessoes.elevada(token)) { a, res -> PainelArmazem.registrar(app, ip, a, res) }) {
        is PainelServicos.Resultado.Ok -> json(200, r.estado)
        is PainelServicos.Resultado.Erro -> erro(r.codigo, r.mensagem)
        PainelServicos.Resultado.PrecisaPin -> precisaPin()
    }
}

internal fun PainelWeb.servicosQr(req: Requisicao): Resposta {
    val sv = ServicosFilmes.Servico.de(req.consulta["servico"]) ?: return erro(404, "serviço desconhecido")
    val s = ServicosContas.sessao(sv)?.takeIf { it.estado == ServicosContas.EstadoLogin.ESPERANDO } ?: return erro(404, "sem código agora")
    return Resposta(200, "image/png", QrCodigo.png(s.codigo.urlQr), mapOf("Cache-Control" to "no-store"))
}

internal fun PainelWeb.listarPerfis(): Resposta {
    val perfis = Perfil.perfis(app)
    val google = Perfil.contas(app).size
    val locais = LocalProfileStore.list(app).size
    return json(200, JSONObject().put("google", LoginGoogle.configurado(app))
        .put("podeCriar", !ModoVisita.ativo(app) && LocalProfiles.canCreate(google, locais))
        .put("visita", ModoVisita.ativo(app))
        .put("contas", org.json.JSONArray().apply {
            for (c in perfis) put(JSONObject().put("conta", c).put("local", Perfil.ehLocal(c))
                .put("foto", FotoPerfil.arquivo(app, c, perfis)?.lastModified() ?: 0L).put("manual", FotoPerfil.manual(app, c))
                .put("nome", Perfil.nomeGuardado(app, c) ?: "")
                // O nome que a TV mostra (Perfil.nome: o guardado, "Pessoa" num local sem nome, o usuário do
                // e-mail numa conta): o painel usa no título do apagar e na inicial, nunca um "“”" vazio.
                .put("mostrar", Perfil.nome(app, c)))
        }))
}

internal fun PainelWeb.perfilNome(req: Requisicao, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "corpo inválido")
    val conta = PanelProfiles.perfilConhecido(o.optText("conta"), Perfil.perfis(app))
        ?: return erro(404, "essa conta não está nesta TV")
    PanelProfiles.recusaNome(conta, Perfil.limparNome(o.optText("nome")))?.let { return erro(400, it) }
    Perfil.definirNome(app, conta, o.optText("nome"))
    PainelArmazem.registrar(app, ip, "nome do perfil", "ok")   // sem o e-mail nem o nome no registro
    return json(200, JSONObject().put("ok", true).put("nome", Perfil.nome(app, conta)))
}

internal fun PainelWeb.perfilFoto(req: Requisicao, ip: String): Resposta {
    val perfis = Perfil.perfis(app)
    val conta = PanelProfiles.perfilConhecido(req.consulta["conta"], perfis)
        ?: return erro(404, "essa conta não está nesta TV")
    when (req.metodo) {
        "GET" -> {
            val f = FotoPerfil.arquivo(app, conta, perfis) ?: return erro(404, "essa conta está sem foto")
            return Resposta(200, "image/jpeg", f.readBytes(), mapOf("Cache-Control" to "no-store"))
        }
        "POST" -> {
            val motivo = FotoPerfil.receber(app, conta, req.tamanho, req.fluxoCorpo(), manual = true, conhecidos = perfis)
            PainelArmazem.registrar(app, ip, "enviar foto do perfil", motivo ?: "ok")   // sem o e-mail no registro
            return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(400, motivo)
        }
    }
    return erro(404, "não existe")
}

internal fun PainelWeb.perfilFotoApagar(req: Requisicao, ip: String): Resposta {
    val perfis = Perfil.perfis(app)
    val conta = PanelProfiles.perfilConhecido(req.consulta["conta"], perfis)
        ?: return erro(404, "essa conta não está nesta TV")
    val ok = FotoPerfil.remover(app, conta, perfis)
    PainelArmazem.registrar(app, ip, "apagar foto do perfil", if (ok) "ok" else "não existe")
    return if (ok) json(200, JSONObject().put("ok", true)) else erro(404, "essa conta está sem foto")
}
