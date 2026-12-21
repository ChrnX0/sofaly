package br.paulo.tvlauncher.panel

import br.paulo.tvlauncher.family.CategoriasInfantis
import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.panel.PainelWeb.Resposta
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.player.PlayerCarga
import br.paulo.tvlauncher.player.filmes
import br.paulo.tvlauncher.player.series
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: escolher os canais e as categorias bloqueados e as categorias do modo infantil (a mesma função da tela
 * BloqueioCanaisActivity). Rotas /api/parental/… (nomes novos em inglês).
 *
 * Porquê: até aqui o painel só ligava o controle parental; a lista do que bloquear só existia na TV.
 * Regras: as da TV (ControleParental: um só lugar para somar, tirar e para os limites). Mexer em quem vê o quê
 * pede o PIN de novo, como ligar e desligar o controle (PainelConfig). Os canais vêm do cache do player
 * (PlayerCarga.canaisDoCache): este caminho NUNCA baixa lista, para não prender a fila do painel.
 */

/** Canais por página na resposta: uma categoria de 3 mil canais não precisa ir inteira para o celular de uma vez. */
private const val MAX_CANAIS_NA_RESPOSTA = 300

/**
 * Teto do "Ver mais" (14/12/2026): antes o painel parava nos 300 primeiros e o resto só se bloqueava na TV, que por isso
 * não podia sair das Configurações. Acima do teto de bloqueios ([ControleParental.MAX_CANAIS]) não há o que marcar.
 */
private const val MAX_CANAIS_COM_VER_MAIS = ControleParental.MAX_CANAIS

private fun nomeDoGrupo(bruto: String) = bruto.trim()

/** Categorias da TV ao vivo e as do modo infantil (as três telas), com o que está marcado hoje. Só lê cache. */
internal fun PainelWeb.parentalCategorias(): JSONObject {
    val regras = PlayerArmazem.parental(app)
    val canais = PlayerCarga.canaisDoCache(app)
    PlayerArmazem.migrarIdsAntigos(app, canais)   // canal bloqueado pelo id antigo vira o id estável, como na tela da TV
    val atuais = PlayerArmazem.parental(app)
    val porGrupo = canais.groupingBy { nomeDoGrupo(it.grupo) }.eachCount().entries.sortedBy { it.key.lowercase() }
    val bloqueio = JSONArray()
    for ((nome, n) in porGrupo) {
        val bloqueadosNela = canais.count { nomeDoGrupo(it.grupo) == nome && it.id in atuais.canais }
        bloqueio.put(JSONObject().put("nome", nome).put("canais", n).put("bloqueada", nome in atuais.grupos)
            .put("canaisBloqueados", bloqueadosNela))
    }
    val filmes = runCatching { PlayerCarga.filmes(app, soCache = true) }.getOrDefault(emptyList())
    val series = runCatching { PlayerCarga.series(app, soCache = true) }.getOrDefault(emptyList())
    val infantis = JSONArray()
    for (c in CategoriasInfantis.juntar(canais.map { it.grupo }, filmes.map { it.grupo }, series.map { it.grupo })) {
        infantis.put(JSONObject().put("nome", c.nome).put("tv", c.tv).put("filmes", c.filmes).put("series", c.series)
            .put("marcada", c.nome in atuais.infantis))
    }
    return JSONObject().put("ligado", regras.ligado).put("infantilLigado", regras.infantil)
        .put("vazio", canais.isEmpty()).put("categorias", bloqueio).put("infantis", infantis)
        .put("canaisBloqueados", atuais.canais.size).put("categoriasBloqueadas", atuais.grupos.size)
}

/**
 * GET ?grupo=<categoria>[&ate=N]: os N primeiros canais dela (padrão [MAX_CANAIS_NA_RESPOSTA], no máximo
 * [MAX_CANAIS_COM_VER_MAIS]) e se cada um está bloqueado. "total" diz quantos ela tem, para o "Ver mais" do painel.
 */
internal fun PainelWeb.parentalCanais(req: Requisicao): Resposta {
    val grupo = nomeDoGrupo(req.consulta["grupo"] ?: return erro(400, "JSON inválido"))
    val regras = PlayerArmazem.parental(app)
    val daCategoria = PlayerCarga.canaisDoCache(app).filter { nomeDoGrupo(it.grupo) == grupo }
    val lista = JSONArray()
    val ate = (req.consulta["ate"]?.toIntOrNull() ?: MAX_CANAIS_NA_RESPOSTA).coerceIn(1, MAX_CANAIS_COM_VER_MAIS)
    for (c in daCategoria.take(ate)) {
        lista.put(JSONObject().put("id", c.id).put("nome", c.nome).put("bloqueado", c.id in regras.canais))
    }
    return json(200, JSONObject().put("grupo", grupo).put("total", daCategoria.size)
        .put("bloqueadaInteira", grupo in regras.grupos).put("canais", lista))
}

/**
 * {"tipo":"grupo"|"canal"|"infantil","valor":"<categoria ou id do canal>"}: liga ou desliga aquele item (como OK na TV).
 * Pede o PIN de novo. A resposta diz como ficou: {"marcado":true|false,"limite":true quando bateu no teto ou a categoria é adulta}.
 */
internal fun PainelWeb.parentalAlternar(req: Requisicao, token: String?, ip: String): Resposta {
    if (!sessoes.elevada(token)) return precisaPin()
    val o = corpoJson(req) ?: return erro(400, "JSON inválido")
    val tipo = o.optText("tipo")
    val valor = o.optText("valor")
    if (valor.isEmpty() || valor.length > 2000) return erro(400, "valor inválido")
    val antes = PlayerArmazem.parental(app)
    val depois = when (tipo) {
        "grupo" -> ControleParental.alternarGrupo(antes, valor)
        "canal" -> ControleParental.alternarCanal(antes, valor)
        "infantil" -> ControleParental.alternarInfantil(antes, valor)
        else -> return erro(400, "valor inválido")
    }
    if (depois == antes) {
        // Nada mudou: bateu no teto de bloqueios ou a categoria é adulta (não pode ser infantil). Mesmos avisos da TV.
        return json(200, JSONObject().put("marcado", estaMarcado(antes, tipo, valor)).put("limite", true))
    }
    if (!PlayerArmazem.definirParental(app, depois)) return erro(500, "não consegui gravar; tente de novo")
    PainelArmazem.registrar(app, ip, "parental: $tipo", if (tipo == "canal") "1 canal" else valor.take(60))
    return json(200, JSONObject().put("marcado", estaMarcado(depois, tipo, valor)).put("limite", false)
        .put("canaisBloqueados", depois.canais.size).put("categoriasBloqueadas", depois.grupos.size)
        .put("infantis", depois.infantis.size))
}

private fun estaMarcado(r: ControleParental.Regras, tipo: String, valor: String): Boolean = when (tipo) {
    "grupo" -> valor.trim() in r.grupos
    "canal" -> valor in r.canais
    else -> valor.trim() in r.infantis
}
