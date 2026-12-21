package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.network.Dns
import br.paulo.tvlauncher.network.DnsSeguro
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: escolher o DNS privado da TV (a mesma função da tela DnsActivity). Rotas /api/dns/… (nomes novos em inglês).
 * Trocar o DNS muda a rede da TV inteira, então pede o PIN de novo (como o controle dos pais do AdGuard) e usa a mesma
 * rede de segurança da TV (DnsSeguro): se o servidor novo não resolver, volta ao anterior e o painel avisa.
 */

private fun servidorJson(s: Dns.Servidor, ctx: android.content.Context) =
    JSONObject().put("nome", s.nome(ctx)).put("host", s.host)

internal fun PainelWeb.dnsEstado(): JSONObject {
    Dns.guardarAtualSeDesconhecido(app)   // o DNS posto por fora entra na lista de "meus", como na tela da TV
    val atual = Dns.atual(app)
    val meus = Dns.salvos(app).filter { s -> Dns.PRESETS.none { it.host.equals(s.host, ignoreCase = true) } }
    return JSONObject()
        .put("modo", when (atual.modo) { Dns.Modo.AUTOMATICO -> "auto"; Dns.Modo.DESLIGADO -> "off"; Dns.Modo.HOST -> "host" })
        .put("host", atual.host ?: JSONObject.NULL)
        .put("rotulo", Dns.rotulo(app))
        .put("publicos", JSONArray().also { a -> Dns.PRESETS.forEach { a.put(servidorJson(it, app)) } })
        .put("meus", JSONArray().also { a -> meus.forEach { a.put(servidorJson(it, app)) } })
}

/** {"modo":"auto"|"off"|"host","host":"dns.exemplo.com","nome":"opcional"}: só vale com o PIN de novo. */
internal fun PainelWeb.dnsEscolher(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val modo = when (o.optText("modo")) {
        "auto" -> Dns.Modo.AUTOMATICO
        "off" -> Dns.Modo.DESLIGADO
        "host" -> Dns.Modo.HOST
        else -> return erro(400, "modo inválido")
    }
    val host = if (modo == Dns.Modo.HOST) {
        Dns.normalizar(o.optText("host")) ?: return erro(400, "Endereço inválido. Use um nome como dns.exemplo.com (o Android não aceita número de IP).")
    } else null
    val anterior = Dns.atual(app)
    if (!Dns.aplicar(app, modo, host)) return erro(500, "não consegui trocar o servidor de internet da TV")
    Dns.esquecerQueCaiu(app)   // a pessoa escolheu de novo: o aviso de "voltou para o automático" deixa de valer
    if (host != null && Dns.PRESETS.none { it.host.equals(host, ignoreCase = true) }) {
        val nome = o.optText("nome").trim().take(40).ifEmpty { host.substringBefore('.') }
        Dns.salvar(app, Dns.Servidor(nome, host))
    }
    // Mesma rede de segurança da tela da TV: testa a resolução e, se o novo não responder, volta ao anterior.
    val voltou = try { DnsSeguro.conferirDepoisDeTrocar(app, anterior, Dns.Estado(modo, host)) } catch (e: Exception) { false }
    PainelArmazem.registrar(app, ip, "dns: escolher", (host ?: modo.name) + if (voltou) " (voltou ao anterior)" else "")
    return json(200, dnsEstado().put("voltou", voltou))
}

/** {"host":"..."}: tira um servidor salvo da lista, menos o que está em uso (como na TV). */
internal fun PainelWeb.dnsRemover(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val host = Dns.normalizar(o.optText("host")) ?: return erro(400, "Endereço inválido. Use um nome como dns.exemplo.com (o Android não aceita número de IP).")
    val atual = Dns.atual(app)
    if (atual.modo == Dns.Modo.HOST && atual.host.equals(host, ignoreCase = true)) return erro(409, "troque de servidor antes de remover este")
    Dns.remover(app, host)
    PainelArmazem.registrar(app, ip, "dns: remover", host)
    return json(200, dnsEstado())
}

/**
 * Só leitura: resolve um nome de verdade pela rede da TV (o mesmo teste do botão "testar" da tela DnsActivity).
 * Pode levar até ~9 s (Dns.testarResolucao repete enquanto o Android valida o TLS), por isso o painel chama por POST (prazo maior).
 * {"ms": número ou null (nenhum nome resolveu), "tls": DNS privado ativo agora, "cripto": false só no modo Desligado}
 */
internal fun PainelWeb.dnsTestar(): Resposta {
    val modo = Dns.atual(app).modo
    val ms = Dns.testarResolucao(app)
    val situacao = Dns.situacaoDaRede(app)
    return json(200, JSONObject()
        .put("ms", ms ?: JSONObject.NULL)
        .put("tls", situacao.tlsAtivo)
        .put("cripto", modo != Dns.Modo.DESLIGADO))
}
