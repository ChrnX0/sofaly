package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelApps
import br.paulo.tvlauncher.home.MenuApp
import br.paulo.tvlauncher.observer.ObserverStore
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.txt
import org.json.JSONObject

/** Painel web: ações sobre um app (ícone, ocultar, desinstalar, permissões, acesso especial) e instalar APK. Saíram do PainelWeb na refatoração G (02/12/2026). */

internal fun PainelWeb.icone(req: Requisicao, pacote: String): Resposta {
    val (png, etiqueta) = PainelApps.icone(app, pacote) ?: return erro(404, "app não encontrado")
    // O ícone pode ficar no cache do navegador (privado, 1 dia); a etiqueta muda quando o app atualiza.
    val extras = mapOf("Cache-Control" to "private, max-age=86400", "ETag" to etiqueta)
    if (req.cabecalho("if-none-match") == etiqueta) return Resposta(304, null, ByteArray(0), extras)
    return Resposta(200, "image/png", png, extras)
}

internal fun PainelWeb.ocultar(req: Requisicao, pacote: String, ip: String, token: String?): Resposta {
    val oculto = try { JSONObject(req.corpoTexto()).getBoolean("oculto") } catch (e: Exception) { return erro(400, "falta \"oculto\"") }
    // Reexibir pede o PIN de novo (10/11/2026): uma sessão comum (ex.: entrou pelo QR da TV, talvez uma criança) não
    // desfaz o que o dono escondeu. Ocultar continua livre: só deixa a TV mais fechada.
    if (!oculto && !sessoes.elevada(token)) return precisaPin()
    // Ocultar o que a ficha não diz "seguro" (app de sistema, essencial, sem informação) também pede o PIN (20/11/2026).
    if (oculto && !sessoes.elevada(token) && MenuApp.ocultarPedePin(PainelApps.risco(app, pacote) ?: "sem informação")) return precisaPin()
    // Fase 3 do Observador: as conferências de ANTES; 10 min depois ele confere de novo e desfaz se algo parou.
    val antes = if (oculto) runCatching { ObserverStore.onBeforeFreeze(app) }.getOrNull() else null
    val motivo = PainelApps.ocultar(app, pacote, oculto)
    if (motivo == null && antes != null) runCatching { ObserverStore.onStartTrial(app, pacote, antes) }
    PainelArmazem.registrar(app, ip, (if (oculto) "ocultar " else "reexibir ") + pacote, motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.desinstalar(pacote: String, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    confirmarNaTv(Confirmacoes.Acao.REMOVER, txt(R.string.cf_desinstalar_app, pacote), ip)?.let { return it }
    val motivo = PainelApps.desinstalar(app, pacote)
    PainelArmazem.registrar(app, ip, "desinstalar $pacote", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.mudarPermissao(req: Requisicao, pacote: String, token: String?, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val permissao = o.optText("permissao")
    val acao = o.optText("acao")
    // CONCEDER pede o PIN de novo (revisão 09/11/2026), como o Shizuku: um cookie roubado não pode dar câmera,
    // microfone ou localização a um app. Negar e voltar ao padrão continuam livres (só tiram poder).
    if (acao == "conceder" && !sessoes.elevada(token)) return precisaPin()
    if (permissao.length > 200 || !ChecagensPainel.pacoteValido(permissao)) return erro(400, "permissão inválida")
    // Tirar permissão nunca pergunta (fica mais seguro); só dar.
    if (acao == "conceder") confirmarNaTv(Confirmacoes.Acao.PERMISSOES,
        txt(R.string.cf_dar_permissao, permissao.substringAfterLast('.'), pacote), ip)?.let { return it }
    val motivo = PainelPermissoes.mudar(app, pacote, permissao, acao)
    PainelArmazem.registrar(app, ip, "permissão $acao ${permissao.substringAfterLast('.')} em $pacote", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.mudarEspecial(req: Requisicao, pacote: String, token: String?, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val op = o.optText("op")
    val acao = o.optText("acao")
    // PERMITIR pede o PIN de novo (revisão 09/11/2026): "instalar outros apps", "todos os arquivos" e "por cima de
    // outros apps" são poderes grandes. Negar e padrão continuam livres.
    if (acao == "permitir" && !sessoes.elevada(token)) return precisaPin()
    if (acao == "permitir") confirmarNaTv(Confirmacoes.Acao.PERMISSOES, txt(R.string.cf_dar_acesso, op, pacote), ip)?.let { return it }
    val motivo = PainelPermissoes.mudarEspecial(app, pacote, op, acao)
    PainelArmazem.registrar(app, ip, "acesso $acao $op em $pacote", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.instalar(req: Requisicao, token: String?, ip: String): Resposta {
    // Instalar é tão sem volta quanto desinstalar (o app novo pode pedir tudo): PIN de novo, ANTES de ler o arquivo.
    if (!sessoes.elevada(token)) return precisaPin()
    if (req.tamanho <= 0 || req.tamanho > PainelApps.LIMITE_APK) return erro(413, "arquivo vazio ou grande demais")
    // Pergunta antes de ler o arquivo (o nome é o que o navegador mandou; o pacote de verdade vai para o registro).
    confirmarNaTv(Confirmacoes.Acao.INSTALAR, txt(R.string.cf_instalar, req.consulta["nome"]?.take(80) ?: "APK"), ip)?.let { return it }
    val r = PainelApps.instalar(app, req.fluxoCorpo(), req.tamanho)
    val quem = r.pacote?.let { "${r.nome} ($it ${r.versao})" } ?: (req.consulta["nome"]?.take(80) ?: "APK")
    PainelArmazem.registrar(app, ip, "instalar $quem", r.motivo ?: "ok")
    r.motivo?.let { return erro(409, it) }
    return json(200, JSONObject().put("ok", true).put("pacote", r.pacote).put("nome", r.nome).put("versao", r.versao))
}
