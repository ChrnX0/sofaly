package br.paulo.tvlauncher.mcp

import br.paulo.tvlauncher.redactSecrets
import android.util.Log
import br.paulo.tvlauncher.ConfirmacoesTv
import br.paulo.tvlauncher.LoginGoogle
import br.paulo.tvlauncher.Markup
import br.paulo.tvlauncher.mcp.McpServidor.Resposta
import br.paulo.tvlauncher.panel.ControleTentativas
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.panel.Requisicao
import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.takeSafe
import br.paulo.tvlauncher.txt
import java.net.URI
import java.net.URLEncoder
import org.json.JSONObject

// O login OAuth do servidor MCP (McpServidor.kt): a página do PIN, o login pela conta Google e o /token.
// Extensões do McpServidor para enxugar o arquivo (fase 5 da refatoração G), sem mudar comportamento.

internal fun McpServidor.authorize(req: Requisicao): Resposta {
    val tx = McpTextos.de(req.cabecalho("accept-language"))
    val p = if (req.metodo == "POST") form(req.corpoTexto()) ?: return erroOAuth(400, "invalid_request", "corpo mal formado") else req.consulta
    val cliente = p["client_id"]; val redirect = p["redirect_uri"]; val desafio = p["code_challenge"]
    try {
        autorizacao().conferirPedido(cliente, redirect, p["response_type"], desafio, p["code_challenge_method"])
    } catch (e: McpAutorizacao.Erro) {
        return pagina(tx, tx.pedidoInvalido, "<p>${Markup.escape(tx.mensagem(e.descricao))}</p>", null)
    }
    val nome = autorizacao().nomeDoCliente(cliente) ?: "?"
    // Com o login Google configurado, o PIN não vale pela internet (é ele o ponto fraco): só a conta Google.
    if (LoginGoogle.configurado(app)) {
        if (req.metodo == "POST") return pagina(tx, tx.useGoogle, "<p>${tx.useGoogleTexto}</p>", null)
        val s = try { LoginGoogle.iniciar(app, p, prioritaria = autorizacao().temLogin(cliente)) } catch (e: Exception) {
            return pagina(tx, tx.naoDeu, "<p>${Markup.escape(tx.mensagem(e.message?.redactSecrets() ?: "erro ao falar com o Google"))}</p>", null)
        }
        return paginaGoogle(tx, s, nome)
    }
    if (req.metodo != "POST") return paginaPin(tx, p, nome, null, redirect!!)

    synchronized(travaPin) {
        val ctl = controle()
        if (ctl.esgotado() || !ligado(app)) return pagina(tx, tx.desligado, "<p>${tx.desligadoTexto}</p>", null)
        val espera = ctl.esperaMs()
        if (espera > 0) return paginaPin(tx, p, nome, tx.espere((espera + 999) / 1000), redirect!!)
        if (!PainelArmazem.conferirPin(app, p["pin"] ?: "")) {
            PainelArmazem.registrar(app, "internet", "login MCP", "PIN errado")
            return when (val r = ctl.registrarFalha()) {
                is ControleTentativas.Resultado.Errou -> paginaPin(tx, p, nome, tx.pinErrado(r.restantes), redirect!!)
                is ControleTentativas.Resultado.Bloqueou -> paginaPin(tx, p, nome, tx.pinBloqueado(r.ms / 60_000), redirect!!)
                ControleTentativas.Resultado.Desligar -> {
                    prefs(app).edit().putBoolean("ligado", false).apply()
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ ajustar(app); TunelTailscale.ajustar(app) }, 1000)
                    Log.w(TAG, "PIN errado demais: MCP desligado")
                    pagina(tx, tx.desligado, "<p>${tx.pinDemaisTexto}</p>", null)
                }
            }
        }
        ctl.registrarSucesso()
    }
    // Confirmações: PIN certo, e ainda pode precisar do OK na TV (instalação nova). Fora da trava do PIN: espera até 60 s.
    if (!ConfirmacoesTv.permitir(app, Confirmacoes.Acao.MCP_CLIENTE, txt(R.string.cf_conectar, nome.takeSafe(60)), "internet"))
        return pagina(tx, tx.negado, "<p>${tx.negadoTexto}</p>", null)
    val codigo = autorizacao().criarCodigo(cliente!!, redirect!!, desafio!!)
    PainelArmazem.registrar(app, "internet", "login MCP ($nome)", "ok")
    val destino = StringBuilder(redirect).append(if ('?' in redirect) '&' else '?')
        .append("code=").append(URLEncoder.encode(codigo, "UTF-8"))
    p["state"]?.let { destino.append("&state=").append(URLEncoder.encode(it, "UTF-8")) }
    return Resposta(302, null, ByteArray(0), mapOf("Location" to destino.toString()))
}

/** A página do código fica se recarregando aqui até o Google responder (ver LoginGoogle). */
internal fun McpServidor.authorizeGoogle(req: Requisicao): Resposta {
    val tx = McpTextos.de(req.cabecalho("accept-language"))
    val s = LoginGoogle.sessao(req.consulta["s"]) ?: return pagina(tx, tx.vencido, "<p>${tx.vencidoTexto}</p>", null)
    val p = s.pedido
    val cliente = p["client_id"]; val redirect = p["redirect_uri"]; val desafio = p["code_challenge"]
    val nome = autorizacao().nomeDoCliente(cliente) ?: "?"
    return when (s.estado) {
        LoginGoogle.Estado.ESPERANDO -> paginaGoogle(tx, s, nome)
        LoginGoogle.Estado.OK -> {
            synchronized(s) {
                if (s.usada) return pagina(tx, tx.jaUsado, "<p>${tx.jaUsadoTexto}</p>", null)
                s.usada = true
            }
            try { autorizacao().conferirPedido(cliente, redirect, p["response_type"], desafio, p["code_challenge_method"]) }
            catch (e: McpAutorizacao.Erro) { return pagina(tx, tx.pedidoInvalido, "<p>${Markup.escape(tx.mensagem(e.descricao))}</p>", null) }
            // mcp-3: a mesma confirmação do caminho do PIN. Sem ela, quem convencesse alguém da casa a digitar um
            // código em google.com/device ganhava o acesso sem ninguém ver nada na TV. Roda FORA de qualquer
            // synchronized (pode esperar até 60 s pela resposta no controle, e não pode travar outros pedidos).
            if (!ConfirmacoesTv.permitir(app, Confirmacoes.Acao.MCP_CLIENTE, txt(R.string.cf_conectar_conta, nome.takeSafe(60), s.email ?: "?"), "internet"))
                return pagina(tx, tx.negado, "<p>${tx.negadoTexto}</p>", null)
            val codigo = autorizacao().criarCodigo(cliente!!, redirect!!, desafio!!)
            PainelArmazem.registrar(app, "internet", "login MCP Google ($nome)", s.email ?: "?")
            val destino = StringBuilder(redirect).append(if ('?' in redirect) '&' else '?')
                .append("code=").append(URLEncoder.encode(codigo, "UTF-8"))
            p["state"]?.let { destino.append("&state=").append(URLEncoder.encode(it, "UTF-8")) }
            Resposta(302, null, ByteArray(0), mapOf("Location" to destino.toString()))
        }
        else -> {
            PainelArmazem.registrar(app, "internet", "login MCP Google", "recusado: ${s.mensagem.take(120)}")
            pagina(tx, tx.naoLiberado, "<p class=\"aviso\">${Markup.escape(tx.mensagem(s.mensagem))}</p>", null)
        }
    }
}

private fun McpServidor.paginaGoogle(tx: McpTextos, s: LoginGoogle.Sessao, nome: String): Resposta {
    val url = Markup.escape(s.urlVerificacao)
    val corpo = "<p>${tx.querUsar(Markup.escape(nome))}</p>" +
        "<p>${tx.abra("<a href=\"$url\" target=\"_blank\" rel=\"noopener\">$url</a>")}</p>" +
        "<p>${tx.entreGoogle}</p>" +
        "<p style=\"font-size:32px;letter-spacing:4px\"><b>${Markup.escape(s.codigoUsuario)}</b></p>" +
        "<p>${tx.continua}</p>"
    val r = pagina(tx, tx.entrarGoogle, corpo, null)
    return Resposta(r.codigo, r.tipo, r.corpo, r.extras + ("Refresh" to "4; url=/authorize/google?s=${s.id}"))
}

internal fun McpServidor.token(req: Requisicao): Resposta {
    val p = form(req.corpoTexto()) ?: return erroOAuth(400, "invalid_request", "corpo mal formado")
    return try {
        val par = when (p["grant_type"]) {
            "authorization_code" -> autorizacao().trocarCodigo(p["code"], p["client_id"], p["redirect_uri"], p["code_verifier"])
            "refresh_token" -> autorizacao().renovar(p["refresh_token"], p["client_id"])
            else -> return erroOAuth(400, "unsupported_grant_type", "grant_type não suportado")
        }
        json(200, JSONObject().put("access_token", par.acesso).put("token_type", "Bearer")
            .put("expires_in", par.segundos).put("refresh_token", par.renovar), mapOf("Pragma" to "no-cache"))
    } catch (e: McpAutorizacao.Erro) { erroOAuth(400, e.codigo, e.descricao) }
}


private fun McpServidor.paginaPin(tx: McpTextos, p: Map<String, String>, nome: String, aviso: String?, redirect: String): Resposta {
    val ocultos = listOf("client_id", "redirect_uri", "response_type", "code_challenge", "code_challenge_method", "state", "scope", "resource")
        .mapNotNull { k -> p[k]?.let { "<input type=\"hidden\" name=\"$k\" value=\"${Markup.escape(it)}\">" } }.joinToString("")
    // O nome vem do próprio cliente (pode mentir); o destino da volta não: mostramos os dois.
    val destino = try { URI(redirect).host ?: "?" } catch (e: Exception) { "?" }
    val corpo = "<p>${tx.querUsarDestino(Markup.escape(nome), Markup.escape(destino))}</p>" +
        // Dizer a verdade sobre o consentimento (revisão 09/11/2026: a frase fixa "só com OK" ficou errada em 06/11).
        (if (ConfirmacoesTv.modo(app, Confirmacoes.Acao.MCP_ACOES) == Confirmacoes.Modo.PERGUNTAR) "<p>${tx.comOk}</p>"
        else "<p>${tx.semOk}</p>") +
        (aviso?.let { "<p class=\"aviso\">${Markup.escape(it)}</p>" } ?: "") +
        "<form method=\"post\" action=\"/authorize\">$ocultos" +
        "<input name=\"pin\" type=\"password\" inputmode=\"numeric\" autocomplete=\"off\" maxlength=\"12\" placeholder=\"${tx.pinPainel}\" autofocus>" +
        "<button type=\"submit\">${tx.permitir}</button></form>"
    return pagina(tx, tx.entrarTv, corpo, redirect)
}

/** [redirect]: o form-action da CSP precisa permitir o destino do redirecionamento (o navegador confere). */
private fun McpServidor.pagina(tx: McpTextos, titulo: String, corpo: String, redirect: String?): Resposta {
    val origem = redirect?.let { try { URI(it).let { u -> "${u.scheme}://${u.authority}" } } catch (e: Exception) { null } }
    val html = "<!doctype html><html lang=\"${tx.lang}\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<title>${Markup.escape(titulo)}</title><style>body{font-family:sans-serif;background:#111;color:#eee;max-width:420px;margin:40px auto;padding:0 16px}" +
        "input,button{font-size:18px;padding:10px;margin:6px 0;width:100%;box-sizing:border-box}.aviso{color:#f99}</style></head>" +
        "<body><h1>${Markup.escape(titulo)}</h1>$corpo</body></html>"
    val csp = "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'" +
        (origem?.let { " $it" } ?: "")
    return Resposta(200, "text/html; charset=utf-8", html.toByteArray(), mapOf("Content-Security-Policy" to csp, "Vary" to "Accept-Language"))
}
