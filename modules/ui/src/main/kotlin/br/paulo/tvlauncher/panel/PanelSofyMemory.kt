package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.observer.ObserverTv
import br.paulo.tvlauncher.observer.SofyHabitsTv
import br.paulo.tvlauncher.observer.SofyNormsTv
import br.paulo.tvlauncher.observer.SofyRulesTv
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: "O que a Sofy sabe" (as 5 memórias da tela SofyMemoryActivity da TV, com Esquecer).
 * Por quê: a Sofy aprende o normal da casa e age sozinha, e só a TV mostrava o que ela guardou.
 * Para quê: ver e apagar cada memória do celular ou do computador, com o mesmo dado da TV.
 * Como: as mesmas funções de contar e esquecer da TV (ObserverTv, SofyHabitsTv, SofyNormsTv, SofyRulesTv); esquecer pede o PIN.
 */
private class Memory(val id: String, val count: (Context) -> Int, val forget: (Context) -> Unit)

// Mesma lista e mesma ordem da tela da TV.
private val MEMORIES = listOf(
    Memory("use", ObserverTv::knownUseHours, ObserverTv::forgetUseHours),
    Memory("network", ObserverTv::knownNetworkSignals, ObserverTv::forgetNetworkNormal),
    Memory("people", SofyHabitsTv::peopleCount, SofyHabitsTv::forget),
    Memory("home", SofyNormsTv::daysKnown, SofyNormsTv::forget),
    Memory("rules", SofyRulesTv::liveCount, SofyRulesTv::forget),
)

internal fun PainelWeb.sofyMemoryState(): Resposta {
    val itens = JSONArray()
    MEMORIES.forEach { m -> itens.put(JSONObject().put("id", m.id).put("count", runCatching { m.count(app) }.getOrDefault(0))) }
    return json(200, JSONObject().put("items", itens))
}

internal fun PainelWeb.sofyMemoryForget(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = try { JSONObject(req.corpoTexto()) } catch (e: Exception) { return erro(400, "JSON") }
    val id = o.optText("id")
    val quais = if (id == "all") MEMORIES else MEMORIES.filter { it.id == id }
    if (quais.isEmpty()) return erro(400, "memória desconhecida")
    quais.forEach { m -> runCatching { m.forget(app) } }
    PainelArmazem.registrar(app, ip, "O que a Sofy sabe", if (id == "all") "esqueceu tudo" else "esqueceu: $id")
    return sofyMemoryState()
}
