package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.observer.SofyCommunityTv
import br.paulo.tvlauncher.observer.DesempenhoTv
import br.paulo.tvlauncher.observer.SentryTv
import br.paulo.tvlauncher.observer.SofyFleetTv
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONObject

/**
 * Painel web: "Ajudar outras casas", o que vai e o que nunca sai (a mesma verdade da tela HelpOtherHomesActivity).
 * Rotas /api/help-homes/… (nomes novos em inglês).
 *
 * Por quê: o painel só tinha a caixa de ligar; quem liga por lá não via o pacote exato nem sabia que o relato dos
 * consertos (2º consentimento, #541) só se aceita na TV. Para quê: mostrar o que vai hoje, campo por campo, e deixar
 * esquecer o que já foi. O "Sim" dos consertos NÃO se dá por aqui: de propósito, só a tela da TV, com as duas listas
 * diante de quem mora na casa.
 */

/** O estado e o pacote exato de hoje: null = não vai (desligado nesta TV), como na tela "Ver o que vai hoje". */
internal fun PainelWeb.helpHomesEstado(): Resposta {
    val fleet = SofyCommunityTv.fleetConsent(app)
    val lessons = SofyCommunityTv.sharing(app)
    val o = JSONObject().put("community_share", lessons).put("fleet_consent", fleet)
    o.put("today_cases", if (fleet) runCatching { SofyFleetTv.today(app) }.getOrNull() ?: JSONObject.NULL else JSONObject.NULL)
    o.put("today_lessons", if (lessons) runCatching { SofyCommunityTv.todayBody(app) }.getOrNull() ?: JSONObject() else JSONObject.NULL)
    o.put("url_cases", SofyFleetTv.URL_CASES).put("url_lessons", SofyCommunityTv.URL_LESSONS)
    // Relatórios de falhas (Sentry), como na tela da TV: o envelope de hoje e, fora do pacote, qual trava segurou o envio.
    val sentry = SentryTv.on(app)
    o.put("sentry_available", SentryTv.available()).put("sentry_on", sentry).put("url_sentry", SentryTv.url() ?: JSONObject.NULL)
    o.put("today_sentry", if (sentry) runCatching { SentryTv.todayBody(app, DesempenhoTv.lentoParaSentry(app)) }.getOrNull() ?: JSONObject.NULL else JSONObject.NULL)
    o.put("sentry_state", if (sentry) runCatching { SentryTv.state(app, System.currentTimeMillis()) }.getOrNull() ?: JSONObject.NULL else JSONObject.NULL)
    return json(200, o)
}

/** Troca o código desta TV: o que já foi não se liga mais a ela (a mesma ação "Esquecer o que já mandei" da TV). Pede o PIN. */
internal fun PainelWeb.helpHomesEsquecer(token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    SofyFleetTv.forget(app)
    PainelArmazem.registrar(app, ip, "Ajudar outras casas", "esqueceu o que já foi")
    return helpHomesEstado()
}
