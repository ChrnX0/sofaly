package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.observer.SofyMotion
import br.paulo.tvlauncher.observer.SofyVoice
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONObject

/** Painel web: a Sofy (voz, "Ajudar outras casas", a IA do dono) e liberar memória da aba Saúde. Saiu do PainelWeb na refatoração G (02/12/2026). */

internal fun PainelWeb.sofyEstado(): Resposta {
    return json(200, SofyMotion.toJson().put("voice_on", SofyVoice.voiceOn(app)).put("screen_reader", SofyVoice.screenReaderOn(app))
        .put("community_share", br.paulo.tvlauncher.observer.SofyCommunityTv.sharing(app))
        // #541: o "Sim" da tela da TV também manda o relato dos consertos; o painel avisa quando está ligado.
        .put("fleet_consent", br.paulo.tvlauncher.observer.SofyCommunityTv.fleetConsent(app))
        // Relatórios de falhas (Sentry): a mesma chave da tela "Ajudar outras casas" da TV (SentryTv.KEY), desligada de fábrica.
        .put("sentry_available", br.paulo.tvlauncher.observer.SentryTv.available())
        .put("sentry_on", br.paulo.tvlauncher.observer.SentryTv.on(app)))
}

internal fun PainelWeb.sofyMudar(req: Requisicao, ip: String): Resposta {
    val o = try { JSONObject(req.corpoTexto()) } catch (e: Exception) { return erro(400, "JSON") }
    // Ideia 41: "Ajudar outras casas" (manda só pacote, versão e tipo das lições desta TV). Desligar desliga também o
    // relato dos consertos e esquece o que foi (#541); ligar por aqui liga só as fichas (o relato dos consertos tem o seu próprio pedido, "fleet_consent").
    // O 2º consentimento (relato dos consertos): o painel só manda depois de mostrar o que vai e o que nunca sai.
    if (o.has("fleet_consent")) {
        val sim = o.optBoolean("fleet_consent")
        br.paulo.tvlauncher.observer.SofyCommunityTv.setFleet(app, sim)
        PainelArmazem.registrar(app, ip, "Ajudar outras casas: consertos", if (sim) "ligado" else "desligado")
        return json(200, JSONObject().put("ok", true).put("community_share", br.paulo.tvlauncher.observer.SofyCommunityTv.sharing(app))
            .put("fleet_consent", br.paulo.tvlauncher.observer.SofyCommunityTv.fleetConsent(app)))
    }
    // Relatórios de falhas: o mesmo consentimento da TV (SentryTv.set), só ligado depois do quadro com o que vai.
    // Sem DSN neste build (available() = false) não liga: a TV também não mostra a chave.
    if (o.has("sentry_report")) {
        val sim = o.optBoolean("sentry_report") && br.paulo.tvlauncher.observer.SentryTv.available()
        br.paulo.tvlauncher.observer.SentryTv.set(app, sim)
        PainelArmazem.registrar(app, ip, "Relatórios de falhas", if (sim) "ligado" else "desligado")
        return sofyEstado()
    }
    if (o.has("community_share")) {
        val sim = o.optBoolean("community_share")
        br.paulo.tvlauncher.observer.SofyCommunityTv.setSharing(app, sim)
        PainelArmazem.registrar(app, ip, "Ajudar outras casas", if (sim) "ligado" else "desligado")
        return json(200, JSONObject().put("ok", true).put("community_share", br.paulo.tvlauncher.observer.SofyCommunityTv.sharing(app))
            .put("fleet_consent", br.paulo.tvlauncher.observer.SofyCommunityTv.fleetConsent(app)))
    }
    val ligar = try { o.getBoolean("voice") } catch (e: Exception) { return erro(400, "falta voice") }
    SofyVoice.setVoiceOn(app, ligar)
    PainelArmazem.registrar(app, ip, "Sofy fala", if (ligar) "ligada" else "desligada")
    return json(200, JSONObject().put("ok", true).put("voice_on", ligar))
}

internal fun PainelWeb.sofyAiEstado(): Resposta {
    return json(200, br.paulo.tvlauncher.observer.SofyAi.json(app)
        .put("cases", br.paulo.tvlauncher.observer.SofyRepairTv.reportJson(app).optJSONArray("cases")))
}

/** O teto do mês que chega do painel: em dólares, guardado em centavos. */
object PanelSofyBudget {
    const val REFUSED = "Teto inválido: use um número de 0 para cima (0 = sem teto)."

    /** false = veio "budget_usd" e não é um teto (texto, negativo, nulo): o de agora fica. Sem o campo, nada muda. */
    fun apply(ctx: android.content.Context, o: JSONObject): Boolean {
        if (!o.has("budget_usd")) return true
        val cents = br.paulo.tvlauncher.observer.SofyAiRules.centsFromUsd(o.optDouble("budget_usd", Double.NaN)) ?: return false
        br.paulo.tvlauncher.observer.SofyAi.setBudgetCents(ctx, cents)
        return true
    }
}

internal fun PainelWeb.sofyAiMudar(req: Requisicao, ip: String): Resposta {
    val o = try { JSONObject(req.corpoTexto()) } catch (e: Exception) { return erro(400, "JSON") }
    // {"backup":true,...} = a IA RESERVA (segunda chave; também dá a segunda opinião sobre regra nova).
    val slot = if (o.optBoolean("backup")) br.paulo.tvlauncher.observer.SofyAi.BACKUP else ""
    if (o.optBoolean("test")) return json(200, JSONObject().put("ok", br.paulo.tvlauncher.observer.SofyAi.test(app, slot)))
    // Antes de gravar o resto: pedido com teto recusado não muda nada.
    if (!PanelSofyBudget.apply(app, o)) return erro(400, PanelSofyBudget.REFUSED)
    val pronto = br.paulo.tvlauncher.observer.SofyAi.save(app, o.optText("provider"), o.optText("base"), o.optText("model"),
        if (o.has("key")) o.optText("key") else null, slot, if (o.has("model_review")) o.optText("model_review") else null)
    PainelArmazem.registrar(app, ip, if (slot.isEmpty()) "IA da Sofy" else "IA reserva da Sofy", o.optText("provider").ifEmpty { "nenhuma" })
    return json(200, JSONObject().put("ok", true).put("ready", pronto))
}

internal fun PainelWeb.liberarMemoria(ip: String): Resposta {
    val ganho = PainelSaude.liberar(app)
    PainelArmazem.registrar(app, ip, "liberar memória", if (ganho == null) "sem acesso avançado" else "ok, ${ganho / 1048576} MB")
    return if (ganho == null) erro(503, "o acesso avançado do Sofaly não respondeu (a depuração sem fio está ligada?)")
    else json(200, JSONObject().put("ok", true).put("ganho", ganho))
}
