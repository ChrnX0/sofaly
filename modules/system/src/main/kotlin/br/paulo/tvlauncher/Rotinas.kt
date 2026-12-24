package br.paulo.tvlauncher

import br.paulo.tvlauncher.resources.R
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import br.paulo.tvlauncher.alarm.AutoDesligarRegra
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.alarm.RingingAlarm
import br.paulo.tvlauncher.network.Cenas
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import org.json.JSONArray
import org.json.JSONObject

/**
 * Rotinas por horário (05/11/2026, fila longa do brainstorm). Exemplos: "dias úteis 7h: ligar e abrir o app do
 * jornal", "23h: desligar se ninguém mexeu há 1 h". Mesmo jeito do Despertador (Despertador.kt):
 *  - os horários e os dias são iguais aos do alarme (dias = um bit por dia, bit 0 = domingo; 0 = uma vez só);
 *  - só UMA rotina fica agendada no Android por vez, a mais próxima; quando ela roda, agenda a seguinte. Por isso
 *    [agendar] é chamado no boot, ao abrir a HOME e sempre que uma rotina muda.
 *
 * Ações:
 *  - LIGAR: acende a tela (o Chromecast liga a TV pelo HDMI-CEC, como no despertador, testado em 03/11);
 *  - ABRIR: liga e abre um app;
 *  - DESLIGAR: apaga a tela (a TV entra em standby pelo HDMI-CEC). Com [Rotina.ocioso] > 0, só desliga se ninguém
 *    apertou o controle nos últimos N minutos (assim não corta o filme de quem está assistindo).
 *
 * Diferença do despertador: não toca som, não mostra tela própria e usa setExactAndAllowWhileIdle (não aparece o
 * ícone de "próximo alarme" do sistema).
 */
object Rotinas {
    private const val TAG = "TvLauncher.Rotinas"
    private const val PREFS = "rotinas"
    const val EXTRA_ID = "rotina_id"

    // CENA (14/11/2026, ideia 5): roda uma cena (Cenas.kt) pelo nome, com o mesmo catálogo e as mesmas Confirmações.
    enum class Acao(val rotulo: Int) { LIGAR(R.string.rot_ligar), ABRIR(R.string.rot_abrir_um), DESLIGAR(R.string.rot_desligar), CENA(R.string.rot_cena_uma) }

    /** [ocioso]: só para DESLIGAR; minutos sem tecla do controle exigidos (0 = desliga de qualquer jeito). */
    data class Rotina(val id: Int, val hora: Int, val minuto: Int, val dias: Int, val acao: Acao,
                      val pacote: String = "", val ocioso: Int = 0, val ativa: Boolean = true, val cena: String = "")

    /** Opções do "só se ninguém mexeu há…", em minutos. */
    val OCIOSO_OPCOES = listOf(0, 30, 60, 120)

    // ---------------------------------------------------------------- guardar

    fun listar(ctx: Context): List<Rotina> =
        deJson(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lista", "[]") ?: "[]")

    fun deJson(texto: String): List<Rotina> {
        val arr = try { JSONArray(texto) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }.mapNotNull {
            try {
                Rotina(it.getInt("id"), it.getInt("hora").coerceIn(0, 23), it.getInt("minuto").coerceIn(0, 59),
                    it.optInt("dias") and 0b1111111, Acao.valueOf(it.getString("acao")), it.optText("pacote"),
                    it.optInt("ocioso"), it.optBoolean("ativa", true), it.optText("cena"))
            } catch (e: Exception) { null }   // item estragado (backup antigo, versão futura): ignora só ele
        }.sortedWith(compareBy({ it.hora }, { it.minuto }))
    }

    fun paraJson(lista: List<Rotina>): String = JSONArray().apply {
        lista.forEach {
            put(JSONObject().put("id", it.id).put("hora", it.hora).put("minuto", it.minuto).put("dias", it.dias)
                .put("acao", it.acao.name).put("pacote", it.pacote).put("ocioso", it.ocioso).put("ativa", it.ativa).put("cena", it.cena))
        }
    }.toString()

    private fun gravar(ctx: Context, lista: List<Rotina>, reagendar: Boolean = true) {
        // Mudou a lista (a pessoa editou, ligou de novo uma "uma vez"): o alarme anotado não vale mais para o [perdida].
        StoredFile.keepUnreadable(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE), "lista")
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lista", paraJson(lista))
            .remove(ARMADA_ID).remove(ARMADA_EM).apply()
        if (reagendar) agendar(ctx)
    }

    private const val ARMADA_ID = "armada_id"
    private const val ARMADA_EM = "armada_em"

    /** Ler, mudar e gravar juntos (24/12/2026): duas rotinas criadas ao mesmo tempo pelo MCP ficavam uma só. */
    @Synchronized fun salvar(ctx: Context, r: Rotina): Rotina {
        val lista = listar(ctx).toMutableList()
        val nova = if (r.id == 0) r.copy(id = (lista.maxOfOrNull { it.id } ?: 0) + 1) else r
        lista.removeAll { it.id == nova.id }
        lista.add(nova)
        gravar(ctx, lista)
        return nova
    }

    @Synchronized fun apagar(ctx: Context, id: Int) = gravar(ctx, listar(ctx).filter { it.id != id })

    /** Desliga as "uma vez" [ids] que rodaram ou perderam a hora, sem reagendar (quem chama reagenda). */
    @Synchronized private fun desligarUmaVez(ctx: Context, ids: Set<Int>) =
        gravar(ctx, listar(ctx).map { if (it.id in ids) it.copy(ativa = false) else it }, reagendar = false)

    // ---------------------------------------------------------------- agendar

    /** Próxima vez de [r] depois de [agoraMs]; a mesma conta do despertador. */
    fun proximaVez(r: Rotina, agoraMs: Long = System.currentTimeMillis()): Long? =
        if (!r.ativa) null else Despertador.proximaVez(Despertador.Alarme(r.id, r.hora, r.minuto, r.dias, "", true), agoraMs)

    fun proxima(ctx: Context, agoraMs: Long = System.currentTimeMillis()): Pair<Rotina, Long>? =
        listar(ctx).mapNotNull { r -> proximaVez(r, agoraMs)?.let { r to it } }.minByOrNull { it.second }

    private fun pendente(ctx: Context, id: Int) = PendingIntent.getBroadcast(
        ctx, 3, TvScreens.intent(ctx, TvScreens.ROUTINE_RECEIVER).putExtra(EXTRA_ID, id),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * [desde]: a conta começa aí (padrão: agora). O rodar passa a hora da rotina que acabou de rodar (ver lá).
     * [recuperar] = false na restauração de backup: a rotina "armada" que veio no arquivo é de outra hora (ou de outra
     * TV) e não roda aqui sozinha.
     */
    fun agendar(ctx: Context, desde: Long = System.currentTimeMillis(), recuperar: Boolean = true) {
        // Rodar fica fora da trava: a rotina abre app, desliga a TV ou roda uma cena, e isso demora.
        agendarOuPerdida(ctx, desde, recuperar)?.let { rodar(ctx, it, peloAlarme = true) }
    }

    /** Arma a próxima na trava da lista. Devolve a que passou da hora há pouco e precisa rodar já (aí não arma nada). */
    @Synchronized private fun agendarOuPerdida(ctx: Context, desde: Long, recuperar: Boolean): Int? {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return null
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // A armada passou da hora há pouco (até 15 min) sem rodar: a TV reiniciou bem na hora, ou o alarme inexato da
        // Play ainda não tinha chegado quando a HOME reagendou. Roda já; antes o agendar abaixo a empurrava para amanhã
        // (a de "uma vez" rodava amanhã sozinha). O rodar agenda a seguinte (caça 03/12/2026).
        val armadaId = sp.getInt(ARMADA_ID, 0)
        val armadaEm = sp.getLong(ARMADA_EM, 0)
        // Só se ela ainda existe e está ligada: desligar a rotina logo depois da hora também passa por aqui (gravar).
        if (recuperar && recuperavel(armadaId, armadaEm, System.currentTimeMillis()) && listar(ctx).any { it.id == armadaId && it.ativa }) {
            Log.w(TAG, "rotina $armadaId não rodou na hora: rodando agora")
            return armadaId
        }
        // "Uma vez" que perdeu a hora (TV desligada da tomada, sem alarme naquele minuto): desliga em vez de rodar amanhã
        // (caça 02/12/2026; o Despertador já fazia isso no AlarmePerdido).
        perdida(sp.getInt(ARMADA_ID, 0), sp.getLong(ARMADA_EM, 0), System.currentTimeMillis(), listar(ctx))?.let { id ->
            Log.w(TAG, "rotina $id (uma vez) perdeu a hora: desligada")
            desligarUmaVez(ctx, setOf(id))
        }
        val prox = proxima(ctx, desde)
        if (prox == null) { am.cancel(pendente(ctx, 0)); sp.edit().remove(ARMADA_ID).remove(ARMADA_EM).apply(); return null }
        val pi = pendente(ctx, prox.first.id)
        try {
            // Sem alarme exato (build da Play no Android 14 antes do shell próprio liberar): o inexato, com minutos de
            // folga, em vez de nenhum (antes só ia para o log e a rotina nunca rodava; caça 02/12/2026).
            if (android.os.Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prox.second, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prox.second, pi)
        } catch (e: SecurityException) {
            Log.w(TAG, "sem alarme exato, vai inexato: ${e.safeSummary()}")
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, prox.second, pi)
        }
        sp.edit().putInt(ARMADA_ID, prox.first.id).putLong(ARMADA_EM, prox.second).apply()
        Log.i(TAG, "próxima: ${Despertador.horaTexto(Despertador.Alarme(0, prox.first.hora, prox.first.minuto, 0, "", true))} " +
            "${prox.first.acao} (id ${prox.first.id}) em ${(prox.second - System.currentTimeMillis()) / 60000} min")
        return null
    }

    /**
     * A rotina "uma vez" ([Rotina.dias] == 0) que estava armada para [em] e cuja hora passou há mais de 15 min sem rodar
     * (quem roda desliga a "uma vez" antes de reagendar). Null se não há. Puro.
     */
    fun perdida(id: Int, em: Long, agora: Long, todas: List<Rotina>): Int? {
        if (id == 0 || em == 0L || agora - em <= 15 * 60_000L) return null
        return todas.firstOrNull { it.id == id && it.ativa && it.dias == 0 }?.id
    }

    /** A rotina armada para [em] já devia ter rodado, há no máximo 15 min (ainda vale rodar agora)? Puro. */
    fun recuperavel(id: Int, em: Long, agora: Long): Boolean =
        id != 0 && em > 0L && em <= agora && agora - em <= 15 * 60_000L

    /** O mesmo toque de rotina rodando duas vezes (o alarme e o [agendar] que recuperou, quase juntos)? Puro. */
    fun repetida(peloAlarme: Boolean, previsto: Long, rodouEm: Long): Boolean = peloAlarme && previsto > 0 && previsto == rodouEm

    private const val RODOU_EM = "rodou_em"

    // ---------------------------------------------------------------- rodar

    /** Hora (relógio desde o boot) da última tecla do controle, vista pelo serviço de acessibilidade. */
    // 0 = ainda não sei (o processo acabou de subir). Na 1ª consulta conta a partir de agora: depois de um reinício do
    // launcher, prefere NÃO desligar a desligar no meio do filme de alguém.
    @Volatile private var ultimaTecla = 0L
    fun tecla() { ultimaTecla = SystemClock.elapsedRealtime() }
    /** Hora da última tecla (0 = nenhuma vista neste processo). HomeAoAcordar usa. */
    fun teclaEm(): Long = ultimaTecla
    fun minutosSemTecla(): Long {
        if (ultimaTecla == 0L) ultimaTecla = SystemClock.elapsedRealtime()
        return (SystemClock.elapsedRealtime() - ultimaTecla) / 60_000
    }

    /** Chamado pelo RotinaReceiver na hora marcada (e pelo adb, para testar). */
    fun rodar(ctx: Context, id: Int, peloAlarme: Boolean = false) {
        // A armada vai rodar (ou sumiu): o agendar logo abaixo não a recupera de novo.
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        sp.edit().remove(ARMADA_ID).remove(ARMADA_EM).apply()
        val todas = listar(ctx)
        val r = todas.firstOrNull { it.id == id }
        if (r == null) { agendar(ctx); return }
        val agora = System.currentTimeMillis()
        // Alarme muito fora da hora (TV que ligou com o relógio velho e o NTP adiantou: o alarme ficou no passado e
        // disparou na hora): não roda (desligava a TV às 15h com gente vendo). Reagenda a próxima.
        if (peloAlarme && atrasada(r, agora)) {
            Log.w(TAG, "rotina $id fora da hora: pulada")
            // A "uma vez" cuja hora já passou perdeu a vez: desliga (antes ficava ligada e rodava amanhã; caça 02/12/2026).
            // Alarme ADIANTADO (relógio voltou) não conta: a hora dela ainda vem.
            val p = proximaVez(r.copy(ativa = true), agora - 2 * 3600_000L)
            if (p != null && p <= agora) {
                val perdidas = (listOf(r) + mesmoHorario(todas, r, p)).filter { it.dias == 0 }.map { it.id }.toSet()
                if (perdidas.isNotEmpty()) desligarUmaVez(ctx, perdidas)
            }
            agendar(ctx)
            return
        }
        val previsto = horaPrevista(r, agora)
        // Conferir e marcar juntos: a HOME (fila de fundo) e o RotinaReceiver (thread da tela) podem chegar no mesmo instante.
        val jaRodou = synchronized(this) {
            repetida(peloAlarme, previsto, sp.getLong(RODOU_EM, 0)).also { if (!it && peloAlarme) sp.edit().putLong(RODOU_EM, previsto).apply() }
        }
        if (jaRodou) {
            Log.i(TAG, "rotina $id já rodou neste horário: não repito")
            agendar(ctx, maxOf(previsto, agora - 5 * 60_000L)); return
        }
        // Só há UM alarme no sistema (o da mais próxima). Duas rotinas no mesmo minuto: rodam juntas aqui; antes, a
        // segunda era empurrada para o dia seguinte pelo agendar logo abaixo, e nunca rodava (revisão de 15/11/2026).
        val juntas = listOf(r) + mesmoHorario(todas, r, previsto)
        juntas.forEach { executar(ctx, it) }
        // Uma vez só (sem dias marcados): desliga depois de rodar.
        val umaVez = juntas.filter { it.dias == 0 }.map { it.id }.toSet()
        if (umaVez.isNotEmpty()) desligarUmaVez(ctx, umaVez)
        // A próxima conta a partir da hora desta (até 5 min atrás): uma rotina 1 min depois, com este alarme chegando
        // atrasado, ainda roda (o alarme no passado dispara na hora) em vez de pular para amanhã.
        agendar(ctx, maxOf(previsto, agora - 5 * 60_000L))
    }

    /** O alarme de [r] chegou longe da hora marcada (mais de 15 min, ou nenhuma hora marcada perto)? */
    fun atrasada(r: Rotina, agora: Long): Boolean {
        val p = proximaVez(r.copy(ativa = true), agora - 2 * 3600_000L) ?: return true
        return p > agora + 60_000L || agora - p > 15 * 60_000L
    }

    /** A hora em que [r] devia rodar agora (o alarme pode chegar segundos ou minutos atrasado); sem como saber, [agora]. */
    fun horaPrevista(r: Rotina, agora: Long): Long =
        proximaVez(r.copy(ativa = true), agora - 2 * 3600_000L)?.takeIf { it <= agora + 60_000L } ?: agora

    /** As outras rotinas ligadas marcadas para o mesmo instante [previsto] (mesmo minuto e dia). */
    fun mesmoHorario(todas: List<Rotina>, r: Rotina, previsto: Long): List<Rotina> =
        todas.filter { it.id != r.id && proximaVez(it, previsto - 1) == previsto }

    private fun executar(ctx: Context, r: Rotina) {
        Log.i(TAG, "rodando rotina ${r.id}: ${r.acao}")
        when (r.acao) {
            // Tela já acesa e sem protetor = alguém pode estar vendo um filme: "ligar" não tem o que fazer, e abrir a
            // HOME por cima tiraria a pessoa do filme. Com o protetor de tela na frente, acorda normalmente.
            // Com o despertador tocando a TV já acordou: abrir a HOME por cima mandaria o alarme para a soneca.
            Acao.LIGAR -> if (RingingAlarm.active) Log.i(TAG, "despertador tocando: LIGAR não faz nada")
                else if (deveAcordar(r.acao, telaAcesa(ctx), protetorNaTela(ctx), JanelaNaFrente.pacote, ctx.packageName)) acordar(ctx, null)
                else Log.i(TAG, "tela já acesa: LIGAR não faz nada (não interrompo quem está vendo)")
            Acao.ABRIR -> acordar(ctx, r.pacote.ifBlank { null })
            Acao.DESLIGAR -> if (podeDesligar(r.ocioso, minutosSemTecla(), TvAccessibility.on, midiaTocando(ctx))) desligar(ctx)
                else Log.i(TAG, "não desliguei: alguém mexeu no controle há ${minutosSemTecla()} min ou há som tocando (limite ${r.ocioso})")
            // Não acende a tela por conta própria: a cena decide (ex.: "Noite" só apaga a luz).
            Acao.CENA -> Log.i(TAG, Cenas.rodar(ctx, r.cena, "rotina"))
        }
    }

    /**
     * Desligar com condição de ócio: sem o serviço de acessibilidade ninguém vê as teclas, então "ninguém mexeu" não
     * dá para saber; nesse caso NÃO desliga (desligaria no meio do filme). Sem condição (0), desliga sempre.
     * Com som tocando ([midiaTocando]: filme, TV ao vivo, YouTube) quem assiste um filme não aperta tecla: aí só desliga
     * depois do teto do "Desligar sem uso" (AutoDesligarRegra.TETO_MIDIA_MIN, ou o tempo escolhido se for maior).
     * Antes desligava no meio do filme, o que o próprio ajuste promete não fazer (caça 03/12/2026).
     */
    fun podeDesligar(ocioso: Int, minutosSemTecla: Long, vejoTeclas: Boolean, midiaTocando: Boolean = false): Boolean {
        if (ocioso <= 0) return true
        val exigido = if (midiaTocando) maxOf(ocioso, AutoDesligarRegra.TETO_MIDIA_MIN) else ocioso
        return vejoTeclas && minutosSemTecla >= exigido
    }

    /** Algum app está tocando som agora (o mesmo sinal do "Desligar sem uso"). */
    private fun midiaTocando(ctx: Context) =
        runCatching { ctx.getSystemService(android.media.AudioManager::class.java)?.isMusicActive == true }.getOrDefault(false)

    /**
     * A rotina deve abrir a tela de acordar? Só o LIGAR depende do estado: pula SÓ quando há sinal de alguém vendo algo,
     * isto é, tela acesa, sem o protetor e um app que não é a HOME na frente ([appNaFrente], visto pela acessibilidade).
     * Tela "acesa" com a HOME na frente pode ser a TV desligada pelo controle dela com o Chromecast acordado: aí o
     * acordar é o que manda o CEC ligar a TV (revisão da auditoria). O ABRIR troca de app de propósito: sempre roda.
     */
    fun deveAcordar(acao: Acao, telaAcesa: Boolean, protetorNaTela: Boolean, appNaFrente: String? = null,
                    nossoPacote: String = AppIdentity.NEW_PACKAGE): Boolean {
        if (acao != Acao.LIGAR || !telaAcesa || protetorNaTela) return true
        val alguemVendo = appNaFrente != null && appNaFrente != nossoPacote && !AppIdentity.ours(appNaFrente) && appNaFrente != br.paulo.tvlauncher.observer.GoogleHomeTrim.PACKAGE
        return !alguemVendo
    }

    private fun telaAcesa(ctx: Context) = ctx.getSystemService(PowerManager::class.java)?.isInteractive == true

    /**
     * O nosso protetor de tela (ProtetorTela, um DreamService) está rodando? Com ele a tela conta como "acesa" para o
     * Android, mas ninguém está vendo nada. Desde o Android 8, getRunningServices devolve os serviços do PRÓPRIO app,
     * e o protetor roda no nosso processo enquanto aparece. Não verificado na TV.
     */
    @Suppress("DEPRECATION")
    private fun protetorNaTela(ctx: Context): Boolean = try {
        ctx.getSystemService(android.app.ActivityManager::class.java)?.getRunningServices(50)
            ?.any { it.service.className == TvScreensaver.CLASS_NAME } == true
    } catch (e: Exception) { false }

    private fun acordar(ctx: Context, pacote: String?) {
        // A tela própria acende a tela (setTurnScreenOn) e então abre o app. Vinda de segundo plano: liberado porque o
        // launcher tem a permissão de sobreposição (como o BootReceiver).
        // Com o despertador tocando, espera ele ser parado (abrir por cima o mandava para a soneca; RingingAlarm).
        try {
            RingingAlarm.startOrQueue(ctx, Intent().setClassName(ctx, AppIdentity.className("RotinaAcordarActivity"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra("pacote", pacote))
        } catch (e: Exception) { Log.w(TAG, "não consegui acordar a TV: ${e.safeSummary()}") }
    }

    /**
     * Apaga a tela: ação de acessibilidade "bloquear tela" (o mesmo que o botão de ligar do controle) e, se não houver o
     * serviço, o lockNow do Device Owner. Os dois mandam a TV para o standby pelo HDMI-CEC.
     */
    fun desligar(ctx: Context) {
        val app = ctx.applicationContext
        if (!app.getSystemService(PowerManager::class.java).isInteractive) return
        val pelaAcessibilidade = try {
            TvAccessibility.service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) == true
        } catch (e: Exception) { false }
        if (pelaAcessibilidade) return
        try { app.getSystemService(DevicePolicyManager::class.java).lockNow() } catch (e: Exception) { Log.w(TAG, "lockNow: ${e.safeSummary()}") }
    }

    // ---------------------------------------------------------------- textos

    fun descricao(ctx: Context, r: Rotina): String = when (r.acao) {
        Acao.LIGAR -> ctx.getString(R.string.rot_ligar)
        Acao.ABRIR -> ctx.getString(R.string.rot_abrir, rotuloApp(ctx, r.pacote) ?: ctx.getString(R.string.rot_um_app))
        Acao.CENA -> ctx.getString(R.string.rot_cena, r.cena.ifBlank { ctx.getString(R.string.rot_nenhum) })
        Acao.DESLIGAR -> ctx.getString(R.string.rot_desligar) + if (r.ocioso > 0) ctx.getString(R.string.rot_se_ocioso, ociosoTexto(ctx, r.ocioso)) else ""
    }

    fun ociosoTexto(ctx: Context, min: Int) = when { min <= 0 -> ctx.getString(R.string.rot_sempre); min % 60 == 0 -> "${min / 60} h"; else -> "$min min" }

    fun rotuloApp(ctx: Context, pacote: String): String? = if (pacote.isBlank()) null else try {
        ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pacote, 0)).toString()
    } catch (e: Exception) { pacote }
}
