package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.StoredFile
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.optText
import br.paulo.tvlauncher.resources.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * O despertador do launcher: guarda os alarmes e agenda o próximo no Android.
 *
 * Só UM alarme fica agendado no sistema por vez: o mais próximo entre os ligados (e a soneca, se houver).
 * Quando ele toca (AlarmeTocandoActivity), agendamos o seguinte. Por isso [agendar] é chamado sempre que algo muda,
 * no boot (BootReceiver) e ao abrir o launcher: o Android esquece os alarmes agendados quando a TV reinicia.
 *
 * Usa AlarmManager.setAlarmClock: é o tipo "despertador" do Android, que acorda o aparelho mesmo em standby.
 * Alarme à prova de falha (10/11/2026): cada [agendar] confere antes se o toque anterior se perdeu (AlarmeGarantia).
 *
 * Trava: tudo o que lê e grava a lista ou arma o toque roda em synchronized(AlarmeGarantia). Tela, painel e MCP mexem ao
 * mesmo tempo, e sem ela um alarme sumia (24/12/2026). É a MESMA trava do AlarmeGarantia porque os dois se chamam: uma
 * para cada um pararia os dois, um esperando o outro.
 */
object Despertador {
    private const val TAG = "TvLauncher.Alarme"
    const val PREFS = Prefs.DESPERTADOR
    const val EXTRA_ID = "alarme_id"

    /**
     * [dias]: um bit por dia da semana (bit 0 = domingo ... bit 6 = sábado). 0 = toca uma vez só e se desliga.
     * [som]: índice em SomAlarme.NOMES. [rampa]: segundos para o volume subir do mínimo ao máximo (0 = sem rampa).
     * [id] identifica o alarme (a soneca e a tela que toca usam).
     * [bomDia]: ao apertar Parar, a TV abre a previsão e fala "Bom dia", a hora, o tempo e a agenda de hoje.
     * Ligado por padrão, inclusive nos alarmes salvos antes de existir (05/11/2026).
     */
    data class Alarme(val id: Int, val hora: Int, val minuto: Int, val dias: Int, val nome: String, val ativo: Boolean,
                      val som: Int = 0, val rampa: Int = 0, val bomDia: Boolean = true,
                      val cena: String = "")   // ideia 5 (14/11/2026): cena que roda ao apertar Parar ("" = nenhuma)

    // Domingo a sábado, a inicial no idioma da TV ("D S T Q Q S S" / "S M T W T F S"). Lido a cada uso: segue a troca de idioma.
    val NOMES_DIAS: List<String> get() = java.text.DateFormatSymbols.getInstance().weekdays.drop(1).map { it.take(1).uppercase() }

    fun listar(ctx: Context): List<Alarme> {
        val texto = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("alarmes", "[]") ?: "[]"
        val arr = try { JSONArray(texto) } catch (e: Exception) { JSONArray() }
        // Um item estragado (sem id/hora/minuto) é pulado, em vez de derrubar a HOME inteira (revisão do painel, 04/11/2026).
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull {
            try {
                Alarme(it.getInt("id"), it.getInt("hora"), it.getInt("minuto"), it.optInt("dias"), it.optText("nome"), it.optBoolean("ativo", true), it.optInt("som", 0), it.optInt("rampa", 0), it.optBoolean("bom_dia", true), it.optText("cena"))
            } catch (e: org.json.JSONException) { null }
        }.sortedWith(compareBy({ it.hora }, { it.minuto }))
    }

    private fun gravar(ctx: Context, lista: List<Alarme>, reagendar: Boolean = true) {
        val arr = JSONArray()
        lista.forEach {
            arr.put(JSONObject().put("id", it.id).put("hora", it.hora).put("minuto", it.minuto)
                .put("dias", it.dias).put("nome", it.nome).put("ativo", it.ativo).put("som", it.som).put("rampa", it.rampa).put("bom_dia", it.bomDia).put("cena", it.cena))
        }
        StoredFile.keepUnreadable(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE), "alarmes")
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("alarmes", arr.toString()).apply()
        if (reagendar) agendar(ctx)
    }

    /**
     * Desliga os alarmes [ids] sem reagendar: quem chama (AlarmeGarantia.conferir) já está no meio do agendar.
     * Usado para os alarmes de uma vez só que perderam a hora com a TV desligada (não podem ir para amanhã sozinhos).
     */
    fun desligarSemAgendar(ctx: Context, ids: Set<Int>) = synchronized(AlarmeGarantia) {
        gravar(ctx, listar(ctx).map { if (it.id in ids) it.copy(ativo = false) else it }, reagendar = false)
    }

    /** Cria (id 0) ou substitui um alarme. Devolve o alarme salvo. */
    fun salvar(ctx: Context, a: Alarme): Alarme = synchronized(AlarmeGarantia) {
        val lista = listar(ctx).toMutableList()
        val novo = if (a.id == 0) a.copy(id = (lista.maxOfOrNull { it.id } ?: 0) + 1) else a
        lista.removeAll { it.id == novo.id }
        lista.add(novo)
        // Mexeu no alarme que estava na soneca (desligou, mudou a hora): a soneca dele não toca mais.
        if (a.id != 0) limparSonecaDe(ctx, novo.id)
        gravar(ctx, lista)
        novo
    }

    fun apagar(ctx: Context, id: Int) = synchronized(AlarmeGarantia) {
        // Sem isto a soneca do apagado tocaria no alarme novo que herdar o mesmo id (max + 1).
        limparSonecaDe(ctx, id)
        gravar(ctx, listar(ctx).filter { it.id != id })
    }

    /**
     * O alarme [id] tocou ([previsto] = o instante do toque; 0 = sem hora, ex.: teste pelo adb) e foi parado: se era de
     * uma vez só, desliga; agenda o próximo. Os outros alarmes marcados para o MESMO instante ([juntos]) tocaram junto
     * com ele (só um toque fica agendado no Android): também saem da soneca e, se eram de uma vez só, desligam. Antes o
     * segundo alarme das 7:00 nunca tocava e ficava ligado para sempre (caça 03/12/2026).
     */
    fun tocou(ctx: Context, id: Int, previsto: Long = 0L) = synchronized(AlarmeGarantia) {
        val lista = listar(ctx)
        val ids = setOf(id) + juntos(lista, sonecas(ctx), id, previsto).map { it.id }
        // Só a soneca destes: a de outro alarme (o das 7:00 na soneca, o das 7:05 parado) continua valendo.
        gravarSonecas(ctx, sonecas(ctx) - ids)
        val umaVez = lista.filter { it.id in ids && it.dias == 0 && it.ativo }.map { it.id }.toSet()
        if (umaVez.isNotEmpty()) gravar(ctx, lista.map { if (it.id in umaVez) it.copy(ativo = false) else it })
        else agendar(ctx)
    }

    /**
     * Os OUTROS alarmes ligados que tocam no mesmo instante [previsto] que [id] (no horário deles ou na soneca deles).
     * Só um toque fica agendado no Android por vez: a tela que toca representa todos (nome, Bom dia, cenas). Puro.
     */
    fun juntos(lista: List<Alarme>, sonecas: Map<Int, Long>, id: Int, previsto: Long): List<Alarme> {
        if (previsto <= 0) return emptyList()
        return lista.filter { it.id != id && it.ativo && (proximaVez(it, previsto - 1) == previsto || sonecas[it.id] == previsto) }
    }

    /** Os alarmes que tocam junto com o toque [id]/[previsto] que está na tela (ver [juntos]). */
    fun juntos(ctx: Context, id: Int, previsto: Long): List<Alarme> = juntos(listar(ctx), sonecas(ctx), id, previsto)

    /** Soneca: o alarme [id] (e os que tocavam junto com ele, [previsto]) toca de novo daqui a [minutos]. */
    fun soneca(ctx: Context, id: Int, minutos: Int = 10, previsto: Long = 0L) = synchronized(AlarmeGarantia) {
        val em = System.currentTimeMillis() + minutos * 60_000L
        val ids = listOf(id) + juntos(listar(ctx), sonecas(ctx), id, previsto).map { it.id }
        gravarSonecas(ctx, sonecas(ctx) + ids.associateWith { em })
        agendar(ctx)
    }

    /**
     * As sonecas, uma por alarme (id -> quando toca). Antes havia uma vaga só: parar ou adiar OUTRO alarme apagava a
     * soneca que estava esperando, e ela não tocava nem virava aviso (caça 03/12/2026). Lê também a vaga antiga
     * ("soneca_em"/"soneca_id") de quem atualizou com uma soneca correndo.
     */
    fun sonecas(ctx: Context): Map<Int, Long> = sonecasDe(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE))

    private fun sonecasDe(p: android.content.SharedPreferences): Map<Int, Long> {
        val m = HashMap<Int, Long>()
        val antigaEm = p.getLong("soneca_em", 0)
        if (antigaEm > 0) m[p.getInt("soneca_id", -1)] = antigaEm
        runCatching {
            val o = JSONObject(p.getString(CHAVE_SONECAS, null) ?: return@runCatching)
            o.keys().forEach { k -> k.toIntOrNull()?.let { id -> o.optLong(k, 0L).takeIf { it > 0 }?.let { m[id] = it } } }
        }
        return m
    }

    private fun gravarSonecas(ctx: Context, m: Map<Int, Long>) {
        val o = JSONObject()
        m.forEach { (id, em) -> o.put(id.toString(), em) }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("soneca_em").remove("soneca_id")
            .putString(CHAVE_SONECAS, o.toString()).apply()
    }

    private const val CHAVE_SONECAS = "sonecas"

    /** [previsto] é o instante de uma soneca (não de um horário do alarme)? O placar de acertos não conta sonecas. */
    fun ehSoneca(ctx: Context, previsto: Long): Boolean = previsto > 0 && previsto in sonecas(ctx).values

    private fun limparSonecaDe(ctx: Context, id: Int) {
        val m = sonecas(ctx)
        if (id in m) gravarSonecas(ctx, m - id)
    }

    /** Próxima vez que [a] toca depois de [agoraMs], ou null se estiver desligado. */
    fun proximaVez(a: Alarme, agoraMs: Long = System.currentTimeMillis()): Long? =
        if (!a.ativo) null else ProximoAlarme.calcular(a.hora, a.minuto, a.dias, agoraMs)   // a conta mora no ProximoAlarme (testada)

    /** O próximo toque (alarme e quando), considerando a soneca. null = nada agendado. */
    fun proximo(ctx: Context): Pair<Alarme, Long>? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lista = listar(ctx)
        val candidatos = lista.mapNotNull { a -> proximaVez(a)?.let { a to it } }.toMutableList()
        val agora = System.currentTimeMillis()
        sonecasDe(prefs).forEach { (id, em) ->
            if (em > agora) lista.firstOrNull { it.id == id }?.let { candidatos.add(it to em) }
        }
        return candidatos.minByOrNull { it.second }
    }

    /** (Re)agenda no Android o próximo toque. Sem nada para tocar, cancela o que houver. */
    fun agendar(ctx: Context) = synchronized(AlarmeGarantia) { agendarTravado(ctx) }

    private fun agendarTravado(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        // Antes de trocar o próximo toque: o anterior passou sem tocar (TV desligada, reiniciou, relógio pulou)?
        // Toca já (até 15 min de atraso) ou avisa que não tocou. Ver AlarmeGarantia.
        try { AlarmeGarantia.conferir(ctx) } catch (e: Exception) { Log.w(TAG, "conferir alarme perdido: ${e.safeSummary()}") }
        val prox = proximo(ctx)
        // Sem alarme exato (build da Play antes de alguém liberar "Alarmes e lembretes"), o toque vai inexato e pode
        // chegar até 1 h depois: a tela e a conferência sabem disso e não o calam como "atrasado" (caça 03/12/2026).
        val exato = android.os.Build.VERSION.SDK_INT < 31 || runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
        AlarmeGarantia.anotar(ctx, prox?.first?.id ?: 0, prox?.second ?: 0L, inexato = !exato)   // o toque "devido", para a próxima conferência
        fun toque(inexato: Boolean) = PendingIntent.getActivity(
            ctx, 1,
            Intent().setClassName(ctx, TvScreens.className(TvScreens.ALARM_RINGING))   // mesmo componente: o PendingIntent antigo continua o mesmo
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_ID, prox?.first?.id ?: 0)
                .putExtra(AlarmeGarantia.EXTRA_PREVISTO, prox?.second ?: 0L)   // a tela confere se chegou atrasado
                .putExtra(AlarmeGarantia.EXTRA_INEXATO, inexato),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (prox == null) {
            am.cancel(toque(false))
            Log.i(TAG, "nenhum alarme ligado")
            return
        }
        // O segundo PendingIntent é o que o sistema abre se alguém tocar no ícone de "próximo alarme": a lista.
        val mostrar = PendingIntent.getActivity(
            ctx, 2, Intent().setClassName(ctx, TvScreens.className(TvScreens.ALARMS)), PendingIntent.FLAG_IMMUTABLE
        )
        val armadoExato = exato && try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(prox.second, mostrar), toque(false))
            Log.i(TAG, "proximo: ${prox.first.hora}:${"%02d".format(prox.first.minuto)} (id ${prox.first.id}) em ${(prox.second - System.currentTimeMillis()) / 60000} min")
            true
        } catch (e: SecurityException) { Log.w(TAG, "sem permissao de alarme exato: ${e.safeSummary()}"); false }
        if (!armadoExato) {
            // Build da Play (sem USE_EXACT_ALARM) antes de alguém liberar "Alarmes e lembretes": toca com folga (até 1 h).
            if (exato) AlarmeGarantia.anotar(ctx, prox.first.id, prox.second, inexato = true)
            Log.w(TAG, "proximo inexato: id ${prox.first.id}")
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prox.second, toque(true)) }
        }
    }

    /** "07:00" */
    fun horaTexto(a: Alarme) = TimeText.hourMinute(a.hora, a.minuto)

    /** "Todo dia", "Seg a sex", "Só uma vez", ou os dias marcados ("S T Q"). */
    fun diasTexto(ctx: Context, dias: Int): String = when (dias) {
        0 -> ctx.getString(R.string.dia_uma_vez)
        0b1111111 -> ctx.getString(R.string.dia_todo)
        0b0111110 -> ctx.getString(R.string.dia_seg_sex)
        0b1000001 -> ctx.getString(R.string.dia_fim)
        else -> ctx.resources.getStringArray(R.array.dias_curtos).filterIndexed { i, _ -> dias and (1 shl i) != 0 }.joinToString(" ")
    }
}
