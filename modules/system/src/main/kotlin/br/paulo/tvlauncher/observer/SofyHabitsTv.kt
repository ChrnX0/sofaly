package br.paulo.tvlauncher.observer

import br.paulo.tvlauncher.ClockAge
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.media.AudioManager
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Rotinas
import br.paulo.tvlauncher.alarm.AutoOffSetting
import br.paulo.tvlauncher.alarm.Despertador
import br.paulo.tvlauncher.family.ModoVisita
import br.paulo.tvlauncher.family.Perfil
import br.paulo.tvlauncher.family.PerfilDados
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.settings.Extras
import java.util.TimeZone
import org.json.JSONObject

/**
 * A parte do Android dos hábitos de cada pessoa ([SofyHabits], ideias 16 a 22): junta os sinais (ficha dos apps por
 * perfil, volume de cada hora, barramento) e entrega às Sugestões o que propor. Nada aqui muda a TV sozinho.
 */
object SofyHabitsTv {
    private const val TAG = "TvLauncher.SofyHabits"
    /** Teto da noite (ideia 21): % do máximo na Noite da casa ([NoiteCasa]); 0 = desligado. Nas preferências do Extras (vai no backup). */
    const val KEY_NIGHT_CEILING = "sofy_night_ceiling"
    /** 1 = a pessoa desligou o teto da noite em Extras (não sugerir de novo). */
    const val KEY_NIGHT_CEILING_OFF = "sofy_night_ceiling_off"
    private const val DAY_MS = 86_400_000L

    @Volatile private var people: HashMap<String, SofyHabits.Person>? = null
    @Volatile private var lastSave = 0L

    private fun load(ctx: Context): HashMap<String, SofyHabits.Person> = people ?: SofyHabits.fromJson(
        ObserverStore.learning(ctx).getString("habits", null)?.let { runCatching { JSONObject(it) }.getOrNull() }).also { people = it }

    private fun profileKey(ctx: Context) = runCatching { Perfil.chaveDados(ctx) }.getOrDefault("")

    /**
     * Ideia 16: o volume desta hora, na batida do Observador, só com a TV em uso e som tocando. Volume fixo no Android
     * (o som vai pelo HDMI/CEC) = lê a LG pareada, se houver. Sem nenhum dos dois, não aprende (honesto: sem dado).
     */
    fun sampleVolume(ctx: Context, inUse: Boolean, hour: Int) {
        if (!inUse || ModoVisita.ativo(ctx)) return
        val app = ctx.applicationContext
        val am = app.getSystemService(AudioManager::class.java) ?: return
        if (!am.isMusicActive) return
        val id = SofyHabits.profileId(profileKey(app))
        if (!am.isVolumeFixed) {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).takeIf { it > 0 } ?: return
            note(app, id, hour, am.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / max)
        } else if (VolumeLg.configurado(app)) Fundo.rodar("sofy-volume-lg") {
            val v = runCatching { VolumeLg.nivel(app) }.getOrNull() ?: return@rodar
            if (!v.mudo && v.maximo > 0) note(app, id, hour, v.nivel * 100 / v.maximo)
        }
    }

    // Trava do Observador, não uma própria: a batida dele chama o [note] com ela na mão e o [save] a pede pelo learning. Com
    // duas travas, uma batida junto com a gravação do volume da LG parava as duas threads para sempre (24/12/2026).
    private fun note(ctx: Context, id: String, hour: Int, pct: Int): Unit = synchronized(ObserverStore.lock) {
        val all = load(ctx)
        SofyHabits.noteVolume(all.getOrPut(id) { SofyHabits.Person() }, hour, pct.coerceIn(0, 100))
        val now = System.currentTimeMillis()
        if (ClockAge.of(lastSave, now) > 30 * 60_000L) { lastSave = now; save(ctx) }
    }

    fun save(ctx: Context): Unit = synchronized(ObserverStore.lock) {
        val all = people ?: return
        ObserverStore.learning(ctx).edit().putString("habits", SofyHabits.toJson(all).toString()).apply()
    }

    fun json(ctx: Context): JSONObject = SofyHabits.toJson(load(ctx.applicationContext))

    /** "O que a Sofy sabe" (Brainstorm item 28): de quantas pessoas ela tem ficha, e Esquecer todas. */
    fun peopleCount(ctx: Context): Int = runCatching { load(ctx.applicationContext).size }.getOrDefault(0)

    /** Esquece os hábitos do perfil [key] (apagar um perfil local, PR 6). */
    fun forgetProfile(ctx: Context, key: String): Unit = synchronized(ObserverStore.lock) {
        if (key.isEmpty()) return
        val all = load(ctx.applicationContext)
        if (all.remove(SofyHabits.profileId(key)) == null) return
        ObserverStore.learning(ctx.applicationContext).edit().putString("habits", SofyHabits.toJson(all).toString()).apply()
    }

    fun forget(ctx: Context): Unit = synchronized(ObserverStore.lock) {
        people = HashMap(); lastSave = 0L
        ObserverStore.learning(ctx.applicationContext).edit().remove("habits").apply()
    }

    // ---------------------------------------------------------------- o que as Sugestões perguntam

    /** Ideia 21: o teto da noite a propor para quem está na TV, ou null (já tem teto, ou sem dado). */
    fun nightCeiling(ctx: Context): Int? {
        if (Extras.numero(ctx, KEY_NIGHT_CEILING, 0) > 0 || Extras.numero(ctx, KEY_NIGHT_CEILING_OFF, 0) > 0) return null
        return load(ctx)[SofyHabits.profileId(profileKey(ctx))]?.let { SofyHabits.nightCeiling(it) }
    }

    /**
     * Teto escolhido à mão (Extras > Hora de dormir). 0 aqui é "desligado de propósito", não "nunca definido": guarda a
     * marca [KEY_NIGHT_CEILING_OFF] para a Sofy não sugerir de novo o teto que a pessoa acabou de desligar (revisão do #778).
     */
    fun setCeilingByHand(ctx: Context, pct: Int) {
        Extras.definirNumero(ctx, KEY_NIGHT_CEILING, pct)
        Extras.definirNumero(ctx, KEY_NIGHT_CEILING_OFF, if (pct > 0) 0 else 1)
    }

    /** O teto que vale AGORA (hora de dormir das crianças primeiro), em %; null = sem teto. Lido pela tecla de volume. */
    fun ceilingNow(ctx: Context, minuteOfDay: Int): Int? {
        val t = Extras.numero(ctx, KEY_NIGHT_CEILING, 0)
        return t.takeIf { it > 0 && br.paulo.tvlauncher.alarm.NightVolume.naNoite(minuteOfDay,
            br.paulo.tvlauncher.alarm.NoiteCasa.inicio(ctx), br.paulo.tvlauncher.alarm.NoiteCasa.fim(ctx)) }
    }

    /** O horário do teto ("23:00–07:00"), igual ao da Noite da casa. */
    fun nightRange(ctx: Context): String =
        br.paulo.tvlauncher.alarm.NightVolume.faixa(br.paulo.tvlauncher.alarm.NoiteCasa.inicio(ctx), br.paulo.tvlauncher.alarm.NoiteCasa.fim(ctx))

    /** Ideia 20: noites da semana em que ela desligou sozinha (barramento "house.auto_off") e o degrau mais curto. */
    fun dozed(ctx: Context, events: List<SofyBus.Event>): Pair<Int, Int?> {
        val offs = events.filter { it.source == SofyBus.Source.HOUSE && it.kind == "auto_off" }.map { it.at }
        val min = AutoOffSetting.minutes(ctx)
        return SofyHabits.dozedNights(offs, TimeZone.getDefault()) to (if (min > 0) SofyHabits.shorterOff(min, AutoOffSetting.OPTIONS) else null)
    }

    /** Ideia 22: o alarme a adiar e quantos minutos, só se ele ainda existe, está ligado e não passa da meia-noite. */
    fun snooze(ctx: Context, events: List<SofyBus.Event>): Pair<Despertador.Alarme, Int>? {
        val (id, min) = SofyHabits.snoozeShift(events, TimeZone.getDefault()) ?: return null
        val a = runCatching { Despertador.listar(ctx) }.getOrNull()?.firstOrNull { it.id == id && it.ativo } ?: return null
        if (a.hora * 60 + a.minuto + min >= 24 * 60) return null
        return a to min
    }

    /** Ideia 18: a rotina a propor (das aberturas da semana), fora o que já está agendado para abrir. */
    fun routine(ctx: Context, now: Long): SofyHabits.Routine? {
        val opens = opens(ctx, now - 7 * DAY_MS, now)
        val have = runCatching { Rotinas.listar(ctx) }.getOrDefault(emptyList()).filter { it.acao == Rotinas.Acao.ABRIR }.map { it.pacote }.toSet()
        val skip = have + setOf(ctx.packageName, "com.google.android.apps.tv.launcherx", "com.google.android.tvlauncher", "com.android.tv.settings")
        val launchable = AppProfileTv.launchable(ctx)
        return SofyHabits.routine(opens.filter { launchable == null || it.second in launchable }, TimeZone.getDefault(), skip)
    }

    /**
     * Ideia 17: os apps abertos na última meia hora são a cara de outro perfil? Devolve a CONTA desse perfil (para
     * Perfil.definirAtiva), ou null. Só com duas contas ou mais na TV e fora do modo visita.
     */
    fun whoIsWatching(ctx: Context, now: Long): String? {
        if (ModoVisita.ativo(ctx)) return null
        val contas = Perfil.perfis(ctx)   // perfis locais também (01/12/2026): a chave curta deles é o próprio id
        if (contas.size < 2) return null
        val active = profileKey(ctx)
        val fichas = AppProfileTv.opensByProfile(ctx)
        val launchable = AppProfileTv.launchable(ctx)
        val recent = opens(ctx, now - 30 * 60_000L, now).filter { (launchable == null || it.second in launchable) && it.second != ctx.packageName }
            .map { ObserverStore.hours(it.first).second to it.second }.distinct()
        val other = SofyHabits.whoIsWatching(fichas, active, recent) ?: return null
        return contas.firstOrNull { PerfilDados.chaveDoPerfil(it, false) == other }
    }

    /** Ideia 19: o app de costume desta hora para quem está na TV (marca na HOME; a ordem não muda). */
    fun usualNow(ctx: Context, now: Long): String? =
        AppProfileTv.opensByProfile(ctx)[profileKey(ctx)]?.let { SofyHabits.usual(it, ObserverStore.hours(now).second) }

    /** Aberturas de app (ACTIVITY_RESUMED) entre [from] e [to]: instante e pacote. Sem a permissão de uso, vazio. */
    private fun opens(ctx: Context, from: Long, to: Long): List<Pair<Long, String>> = try {
        val ev = ctx.getSystemService(UsageStatsManager::class.java).queryEvents(from, to)
        val e = UsageEvents.Event()
        val out = ArrayList<Pair<Long, String>>()
        var last: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            if (e.eventType != UsageEvents.Event.ACTIVITY_RESUMED) continue
            val p = e.packageName ?: continue
            if (p == last) continue   // trocar de tela dentro do mesmo app não é abrir de novo
            last = p
            out += e.timeStamp to p
        }
        out
    } catch (e: Exception) { Log.w(TAG, "uso: ${e.javaClass.simpleName}"); emptyList() }
}
