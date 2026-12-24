package br.paulo.tvlauncher.panel

import android.content.Context
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.SomAlarme
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.optText
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * Painel web: gestão completa do Despertador (/api/alarms e /api/alarms/delete), com a mesma persistência de
 * [Despertador] usada na TV.
 */
object PanelAlarms {
    private fun alarmeJson(a: Despertador.Alarme): JSONObject = JSONObject()
        .put("id", a.id)
        .put("hora", a.hora)
        .put("minuto", a.minuto)
        .put("horario", "%02d:%02d".format(Locale.ROOT, a.hora, a.minuto))
        .put("dias", a.dias)
        .put("nome", a.nome)
        .put("ativo", a.ativo)
        .put("som", a.som.coerceIn(0, 5))
        .put("rampa", SomAlarme.rampaReal(a.rampa))
        .put("bomDia", a.bomDia)
        .put("cena", a.cena)
        .put("proxima", if (a.ativo) Despertador.proximaVez(a) ?: JSONObject.NULL else JSONObject.NULL)

    fun state(ctx: Context): JSONObject = JSONObject()
        .put("alarmes", JSONArray().also { arr -> Despertador.listar(ctx).forEach { arr.put(alarmeJson(it)) } })
        .put("cenas", JSONArray().also { arr -> Cenas.lista(ctx).forEach { arr.put(it.nome) } })
        .put("rampas", JSONArray(SomAlarme.RAMPAS))

    fun save(ctx: Context, o: JSONObject): JSONObject {
        val id = o.optInt("id", 0)
        if (id < 0) throw IllegalArgumentException("id inválido")
        val guardado = if (id > 0) Despertador.listar(ctx).firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("alarme não encontrado") else null
        // A chave da lista manda só {"id","ativo"}: o resto fica como está na TV. Mandar o alarme inteiro devolvia a
        // hora antiga quando alguém a tinha mudado no controle com o painel aberto.
        if (guardado != null && o.has("ativo") && !o.has("hora") && !o.has("horario")) {
            Despertador.salvar(ctx, guardado.copy(ativo = o.optBoolean("ativo", guardado.ativo)))
            return state(ctx).put("ok", true).put("id", id)
        }

        val hora: Int
        val minuto: Int
        if (o.opt("hora") is Number && o.opt("minuto") is Number) {
            hora = o.getInt("hora")
            minuto = o.getInt("minuto")
        } else {
            val m = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(o.optText("horario", "").trim())
                ?: throw IllegalArgumentException("horário inválido")
            hora = m.groupValues[1].toInt()
            minuto = m.groupValues[2].toInt()
        }
        if (hora !in 0..23 || minuto !in 0..59) throw IllegalArgumentException("horário inválido")

        val dias = o.optInt("dias", 0)
        if (dias !in 0..0b1111111) throw IllegalArgumentException("dias inválidos")

        val som = o.optInt("som", 0)
        if (som !in 0..5) throw IllegalArgumentException("som inválido")

        val rampa = SomAlarme.rampaReal(o.optInt("rampa", SomAlarme.RAMPA_MIN_SEG))
        val nome = o.optText("nome").trim().take(40)
        val ativo = o.optBoolean("ativo", true)
        val bomDia = o.optBoolean("bomDia", true)
        val cena = o.optText("cena").trim()
        if (cena.isNotEmpty() && !Cenas.nomeValido(cena)) throw IllegalArgumentException("cena inválida")

        val salvo = Despertador.salvar(ctx, Despertador.Alarme(id, hora, minuto, dias, nome, ativo, som, rampa, bomDia, cena))
        return state(ctx).put("ok", true).put("id", salvo.id)
    }

    fun delete(ctx: Context, o: JSONObject): JSONObject {
        val id = o.optInt("id", -1)
        if (id <= 0 || Despertador.listar(ctx).none { it.id == id }) throw IllegalArgumentException("alarme não encontrado")
        Despertador.apagar(ctx, id)
        return state(ctx).put("ok", true)
    }
}
