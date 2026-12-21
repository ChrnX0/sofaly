package br.paulo.tvlauncher.panel

import android.os.Handler
import android.os.Looper
import br.paulo.tvlauncher.AvisoTv
import br.paulo.tvlauncher.Compartilhar
import br.paulo.tvlauncher.Gatilhos
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.TvOwner
import br.paulo.tvlauncher.alarm.AutoDesligar
import br.paulo.tvlauncher.family.Recado
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.weather.LocalClima
import org.json.JSONArray
import org.json.JSONObject

/** Painel web: a tela e o controle da TV (foto, tecla, texto, compartilhar, recado), o desligamento automático, o clima e reiniciar. Saíram do PainelWeb na refatoração G (02/12/2026). */

internal fun PainelWeb.acaoApp(ip: String, acao: String, pacote: String, fazer: () -> String?): Resposta {
    val motivo = fazer()
    PainelArmazem.registrar(app, ip, "$acao $pacote", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.fotoTela(): Resposta {
    // TV em espera: a tela está apagada e o Android recusa a foto. Responde já, com o motivo claro, sem acordar nada.
    val pm = app.getSystemService(android.os.PowerManager::class.java)
    if (pm != null && !pm.isInteractive) return erro(409, "A TV está em espera. Toque em Acordar para ver a tela.")
    val (jpg, motivo) = PainelControle.foto()
    return if (jpg != null) Resposta(200, "image/jpeg", jpg) else erro(503, motivo ?: "sem foto")
}

internal fun PainelWeb.tecla(req: Requisicao): Resposta {
    val nome = corpoJson(req)?.optText("tecla") ?: return erro(400, "JSON inválido")
    val motivo = PainelControle.tecla(app, nome)
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

internal fun PainelWeb.texto(req: Requisicao, ip: String): Resposta {
    val t = corpoJson(req)?.optText("texto") ?: return erro(400, "JSON inválido")
    val motivo = PainelControle.digitar(app, t)
    // O texto em si não vai para o registro (pode ser uma senha digitada pelo painel).
    PainelArmazem.registrar(app, ip, "digitar ${t.length} caractere(s)", motivo ?: "ok")
    return if (motivo == null) json(200, JSONObject().put("ok", true)) else erro(409, motivo)
}

/** Ideia 55: o que veio do "compartilhar" do celular ({titulo, texto, url}); decide em Compartilhar.kt. */
internal fun PainelWeb.compartilhar(req: Requisicao, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val d = Compartilhar.decidir(o.optText("titulo"), o.optText("texto"), o.optText("url"))
        ?: return erro(400, "nada para mandar à TV")
    PainelArmazem.registrar(app, ip, "compartilhado: ${d.tipo.name.lowercase()}", "")
    return when (d.tipo) {
        Compartilhar.Tipo.RECADO -> {
            val r = TvNotice.show(app, app.getString(br.paulo.tvlauncher.resources.R.string.pg_recado), d.valor, 60, sound = true, keepIfScreenOff = true)
            Gatilhos.disparar(app, Gatilhos.Evento.RECADO_CHEGOU)   // elevação 10.6
            if (r == TvNotice.Result.SHOWN || r == TvNotice.Result.KEPT || r == TvNotice.Result.HELD) json(200, JSONObject().put("ok", true).put("feito", "recado"))
            else erro(409, "a acessibilidade do Sofaly está desligada na TV: sem ela o recado não aparece")
        }
        else -> (if (d.tipo == Compartilhar.Tipo.LINK) PainelControle.abrirNoNavegador(app, d.valor) else PainelControle.abrirLink(app, d.valor))?.let { erro(409, it) }
            ?: json(200, JSONObject().put("ok", true).put("feito", if (d.tipo == Compartilhar.Tipo.YOUTUBE) "youtube" else "link"))
    }
}

/** Recado na TV (05/11/2026): {texto, segundos, som}. Ver Recado.kt e AvisoTv.kt. */
internal fun PainelWeb.recado(req: Requisicao, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val texto = Recado.limpar(o.optText("texto"))
        ?: return erro(400, "escreva o recado (até ${Recado.MAX_CARACTERES} caracteres)")
    val segundos = Recado.duracao(if (o.has("segundos")) o.optInt("segundos") else null)
    val r = TvNotice.show(app, app.getString(br.paulo.tvlauncher.resources.R.string.pg_recado), texto, segundos, sound = o.optBoolean("som", true), keepIfScreenOff = true)
    Gatilhos.disparar(app, Gatilhos.Evento.RECADO_CHEGOU)   // elevação 10.6
    // O texto não vai para o registro, só o tamanho (mesma regra do "digitar"): o registro é para ver o que mexeu na TV.
    PainelArmazem.registrar(app, ip, "recado de ${texto.length} caractere(s)", r.word)
    return when (r) {
        TvNotice.Result.SHOWN -> json(200, JSONObject().put("ok", true).put("situacao", "na tela"))
        TvNotice.Result.KEPT -> json(200, JSONObject().put("ok", true).put("situacao", "guardado"))
        TvNotice.Result.HELD -> json(200, JSONObject().put("ok", true).put("situacao", "segurado"))
        else -> erro(409, "a acessibilidade do Sofaly está desligada na TV: sem ela o recado não aparece")
    }
}

internal fun PainelWeb.autoDesligar() = json(200, JSONObject()
    .put("minutos", AutoDesligar.minutos(app))
    .put("opcoes", org.json.JSONArray(AutoDesligar.OPCOES))
    .put("ultimoDesligamento", AutoDesligar.ultimoDesligamento))

/** O endereço do clima (ou null) e o ponto que a última busca usou. */
internal fun PainelWeb.estadoClima(): JSONObject {
    val fixo = LocalClima.ler(app)
    return JSONObject()
        .put("fixo", fixo?.let { JSONObject().put("nome", it.nome).put("cep", it.cep).put("numero", it.numero).put("descricao", LocalClima.descrever(it)) } ?: JSONObject.NULL)
        .put("usado", br.paulo.tvlauncher.weather.SavedWeather.savedPlace(app)?.let { (la, lo) -> JSONObject().put("lat", la).put("lon", lo) } ?: JSONObject.NULL)
}

/** {"cep","numero"} cadastra o endereço; {"cidade"} cadastra uma cidade de qualquer país (ideia 40); {"automatico":true} apaga. */
internal fun PainelWeb.mudarClima(req: Requisicao, ip: String): Resposta {
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    when {
        o.optBoolean("automatico", false) -> {
            LocalClima.limpar(app)
            PainelArmazem.registrar(app, ip, "clima: localização automática", "ok")
        }
        o.optText("cidade").isNotBlank() && o.optText("cep").isBlank() -> {
            val lugar = LocalClima.definirPorCidade(app, o.optText("cidade"))
                .getOrElse { return erro(400, it.message ?: "não achei essa cidade") }
            PainelArmazem.registrar(app, ip, "clima: cidade \"${lugar.nome}\"", "ok")
        }
        else -> {
            // CEP + número -> ViaCEP + Nominatim (alguns segundos; esta thread é do pedido, não da tela).
            val lugar = LocalClima.definirPorCep(app, o.optText("cep"), o.optText("numero"))
                .getOrElse { return erro(400, it.message ?: "não achei esse endereço") }
            // O endereço não vai para o registro (é a casa), só o bairro.
            PainelArmazem.registrar(app, ip, "clima: endereço em \"${lugar.nome}\"", "ok")
        }
    }
    return json(200, estadoClima().put("ok", true))
}

internal fun PainelWeb.reiniciarTv(token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    PainelArmazem.registrar(app, ip, "reiniciar a TV", "pedido")
    // Depois da resposta sair: senão o navegador fica sem saber se deu certo.
    Handler(Looper.getMainLooper()).postDelayed({ TvOwner.reboot(app) }, 1500)
    return json(200, JSONObject().put("ok", true))
}
