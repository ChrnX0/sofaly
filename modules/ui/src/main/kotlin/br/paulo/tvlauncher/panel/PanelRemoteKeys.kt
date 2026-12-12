package br.paulo.tvlauncher.panel

import android.content.Context
import android.view.KeyEvent
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.input.RemapTeclas
import br.paulo.tvlauncher.network.Cenas
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: configuração completa dos botões livres do controle remoto (/api/remote-keys), compartilhando
 * a persistência de [RemapTeclas] usada por TeclasActivity.
 */
object PanelRemoteKeys {
    private fun grupoDe(tecla: Int): String = when {
        tecla in RemapTeclas.APP -> "app"
        tecla in RemapTeclas.CORES -> "cor"
        else -> "numero"
    }

    private fun nomeEstavel(ctx: Context, tecla: Int): String = when (tecla) {
        KeyEvent.KEYCODE_BUTTON_4 -> "Netflix"
        KeyEvent.KEYCODE_BUTTON_3 -> "YouTube"
        KeyEvent.KEYCODE_PROG_RED -> "Vermelha"
        KeyEvent.KEYCODE_PROG_GREEN -> "Verde"
        KeyEvent.KEYCODE_PROG_YELLOW -> "Amarela"
        KeyEvent.KEYCODE_PROG_BLUE -> "Azul"
        in RemapTeclas.NUMEROS -> (tecla - KeyEvent.KEYCODE_0).toString()
        else -> RemapTeclas.nome(ctx, tecla)
    }

    fun state(ctx: Context): JSONObject {
        val rotulosApps = JSONObject()
        val teclas = JSONArray()
        val todos = RemapTeclas.APP + RemapTeclas.CORES + RemapTeclas.NUMEROS
        for (t in todos) {
            val gestosMap = RemapTeclas.da(ctx, t)
            val gestosJson = JSONObject()
            for (g in RemapTeclas.Gesto.values()) {
                val v = gestosMap[g].orEmpty()
                gestosJson.put(g.chave, v)
                if (v.startsWith("app:")) {
                    val pkg = v.removePrefix("app:")
                    if (!rotulosApps.has(pkg)) rotulosApps.put(pkg, Rotinas.rotuloApp(ctx, pkg) ?: pkg)
                }
            }
            teclas.put(JSONObject()
                .put("codigo", t)
                .put("grupo", grupoDe(t))
                .put("nome", nomeEstavel(ctx, t))
                .put("soNaHome", RemapTeclas.soNaHome(t))
                .put("gestos", gestosJson))
        }
        val cenas = JSONArray().also { arr -> Cenas.lista(ctx).forEach { arr.put(it.nome) } }
        return JSONObject()
            .put("teclas", teclas)
            .put("cenas", cenas)
            .put("rotulosApps", rotulosApps)
    }

    fun save(ctx: Context, o: JSONObject): JSONObject {
        val tecla = o.optInt("tecla", -1)
        if (!RemapTeclas.livre(tecla)) throw IllegalArgumentException("botão não permitido")
        val gestosObj = o.optJSONObject("gestos") ?: throw IllegalArgumentException("gestos inválidos")
        val mapa = HashMap<RemapTeclas.Gesto, String>()
        for (g in RemapTeclas.Gesto.values()) {
            val raw = if (gestosObj.isNull(g.chave)) "" else gestosObj.optString(g.chave, "").trim()
            if (raw.isEmpty()) continue
            if (!RemapTeclas.atalhoValido(raw)) throw IllegalArgumentException("atalho inválido")
            mapa[g] = raw
        }
        RemapTeclas.salvar(ctx, tecla, mapa)
        return state(ctx).put("ok", true)
    }
}
