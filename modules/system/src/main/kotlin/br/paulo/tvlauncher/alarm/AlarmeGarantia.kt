package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.safeSummary
import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TvNotice
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.Avisos
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.network.LgNetcast
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.observer.MedidasTv

/**
 * "Alarme à prova de falha" (10/11/2026), a parte que mexe na TV. As regras (testadas) moram em AlarmePerdido.kt.
 *
 * 1. Alarme perdido: o Despertador anota aqui o próximo toque a cada agendamento ([anotar]). Antes de agendar de novo,
 *    [conferir] olha se esse toque passou sem tocar: até 15 min de atraso, toca já; depois disso, mostra o aviso
 *    "o despertador das 6:30 não tocou porque a TV estava desligada" e desliga os alarmes de uma vez só que perderam
 *    a vez. Quem chama: Despertador.agendar (no boot, quando o relógio muda, ao abrir a HOME, ao salvar um alarme).
 * 2. Volume garantido: [subirVolume] ao começar a tocar e [devolverVolume] ao parar (AlarmeTocandoActivity).
 *
 * O estado fica nas prefs "despertador_estado", FORA do backup de propósito: um backup antigo restaurado traria um
 * "próximo toque" do passado e geraria um aviso falso de alarme perdido.
 */
object AlarmeGarantia {
    private const val TAG = "TvLauncher.Alarme"
    private const val PREFS = "despertador_estado"
    /** O volume mínimo fica nas prefs do despertador (essas vão no backup: é uma escolha do dono). */
    private const val PREFS_DESPERTADOR = Prefs.DESPERTADOR
    const val CHAVE_VOLUME = "volume_minimo"
    const val EXTRA_PREVISTO = "alarme_previsto_em"
    /** A tela foi aberta pela conferência, que já decidiu tocar (dentro da tolerância): a tela não confere o atraso. */
    const val EXTRA_JA_CONFERIDO = "alarme_ja_conferido"
    /** Com o "Bom dia" ligado, o volume só volta depois desse tempo (a fala da previsão não pode sair muda). */
    const val ESPERA_BOM_DIA_MS = 90_000L
    /** Aviso que não conseguiu aparecer (acessibilidade fora): tenta de novo nas próximas conferências por até 24 h. */
    private const val AVISO_VALIDADE_MS = 24 * 60 * 60_000L

    private val principal = Handler(Looper.getMainLooper())
    private var conferindo = false   // conferir() pode desligar alarmes, o que chama agendar() de novo: evita a volta
    @Volatile private var avisando = false   // já há um aviso tentando de 15 em 15 s: a conferência não começa outro

    // ---------------------------------------------------------------- alarme perdido

    /** O toque foi armado inexato (sem permissão de alarme exato): o Android pode entregá-lo até 1 h depois. */
    const val EXTRA_INEXATO = "alarme_inexato"

    /** O Despertador acabou de agendar [id] para [em] (0 = nada agendado); [inexato] = sem alarme exato. */
    @Synchronized fun anotar(ctx: Context, id: Int, em: Long, inexato: Boolean = false) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("devido_em", em).putInt("devido_id", id)
            .putBoolean("devido_inexato", inexato).apply()
    }

    /** A tela do alarme começou a tocar o toque previsto para [previsto]: está resolvido (não é "perdido"). */
    @Synchronized fun marcarTocou(ctx: Context, previsto: Long) {
        if (previsto <= 0) return
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        p.edit().putLong("tocou_em", maxOf(previsto, p.getLong("tocou_em", 0)))
            .putLong("resolvido_ate", maxOf(previsto, p.getLong("resolvido_ate", 0))).apply()
        // Soneca não é um toque a mais no placar (3 sonecas contavam como 4 acertos): só o toque do alarme conta.
        if (!Despertador.ehSoneca(ctx, previsto)) anotarAcerto(ctx, previsto, AcertoAlarme.classificar(previsto, System.currentTimeMillis()))
    }

    /** Placar (elevação 10.2): "tocou na hora em N de N". Fora da thread de quem chamou (a tela do alarme). */
    private fun anotarAcerto(ctx: Context, previsto: Long, r: AcertoAlarme.Resultado) {
        val app = ctx.applicationContext
        Fundo.rodar("acerto-alarme") { MedidasTv.anotarAlarme(app, previsto, r) }
    }

    /** Este toque já tocou antes? (o Android pode entregar o mesmo pedido duas vezes: nós e o AlarmManager.) */
    fun jaTocou(ctx: Context, previsto: Long): Boolean =
        previsto > 0 && previsto <= ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("tocou_em", 0)

    /** O toque chegou tarde demais (o relógio pulou para frente com o alarme agendado)? Aí não toca: vira aviso. */
    fun atrasado(previsto: Long, agora: Long = System.currentTimeMillis(), inexato: Boolean = false) =
        AlarmePerdido.atrasado(previsto, agora, inexato)

    /**
     * Confere se o toque anotado passou sem tocar e resolve: toca já, ou avisa. Chamado no começo de
     * Despertador.agendar, ANTES de o próximo toque substituir o anotado.
     */
    @Synchronized
    fun conferir(ctx: Context) {
        if (conferindo) return
        val app = ctx.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        reenviarPendente(app, p)
        val agora = System.currentTimeMillis()
        voltarMarcas(p, agora)
        val devidoEm = p.getLong("devido_em", 0)
        val itens = Despertador.listar(app).map { AlarmePerdido.Item(it.id, it.hora, it.minuto, it.dias, it.ativo) }
        val av = AlarmePerdido.avaliar(itens, devidoEm, p.getInt("devido_id", 0), p.getLong("resolvido_ate", 0), agora,
            tolerancia = AlarmePerdido.tolerancia(p.getBoolean("devido_inexato", false)))
        if (devidoEm in 1..agora) p.edit().putLong("resolvido_ate", maxOf(devidoEm, p.getLong("resolvido_ate", 0))).apply()
        if (av.vazia) return
        conferindo = true
        try {
            av.tocarAgora?.let { t ->
                // O Android perdeu o agendamento (a TV reiniciou na hora) ou o pedido ainda não chegou: abre a tela já.
                // Se o AlarmManager também entregar, a tela vê que é o mesmo toque (jaTocou) e não toca duas vezes.
                Log.i(TAG, "toque das ${Despertador.horaTexto(Despertador.Alarme(t.id, t.hora, t.minuto, 0, "", true))} atrasado ${(agora - t.em) / 1000}s: tocando agora")
                try {
                    app.startActivity(Intent().setClassName(app, TvScreens.className(TvScreens.ALARM_RINGING))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        .putExtra(Despertador.EXTRA_ID, t.id).putExtra(EXTRA_PREVISTO, t.em).putExtra(EXTRA_JA_CONFERIDO, true))
                } catch (e: Exception) { Log.w(TAG, "não abri a tela do alarme: ${e.safeSummary()}") }
            }
            if (av.desligar.isNotEmpty()) Despertador.desligarSemAgendar(app, av.desligar)
            av.perdidos.forEach { anotarAcerto(app, it.em, AcertoAlarme.Resultado.PERDIDO) }
            if (av.perdidos.isNotEmpty()) {
                Log.i(TAG, "alarmes perdidos: ${av.perdidos.joinToString { AlarmePerdido.horaFalada(it.hora, it.minuto) }}")
                avisar(app, textoAviso(app, av.perdidos))
            }
        } finally { conferindo = false }
    }

    /**
     * O relógio voltou depois de ficar adiantado (alguém testou o alarme mudando a hora, ou o relógio da TV estava na
     * frente): as marcas "tocou" e "resolvido" ficaram no futuro e calariam o toque de verdade daquela hora como
     * "repetido" (caça 03/12/2026). Baixa para agora (AlarmePerdido.marcaNoRelogio).
     */
    private fun voltarMarcas(p: android.content.SharedPreferences, agora: Long) {
        val tocou = p.getLong("tocou_em", 0); val resolvido = p.getLong("resolvido_ate", 0)
        val t = AlarmePerdido.marcaNoRelogio(tocou, agora); val r = AlarmePerdido.marcaNoRelogio(resolvido, agora)
        if (t == tocou && r == resolvido) return
        Log.i(TAG, "relógio voltou: marcas do alarme baixadas para agora")
        p.edit().putLong("tocou_em", t).putLong("resolvido_ate", r).apply()
    }

    /**
     * A tela do alarme recebeu um toque tarde demais (o relógio pulou para frente com o alarme agendado) e não tocou.
     * Avisa (se a conferência ainda não avisou deste toque), desliga o alarme se era de uma vez só e agenda o próximo.
     */
    @Synchronized fun desistiuAtrasado(ctx: Context, id: Int, previsto: Long) {
        val app = ctx.applicationContext
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val a = Despertador.listar(app).firstOrNull { it.id == id }
        if (a != null && previsto > p.getLong("resolvido_ate", 0)) {
            p.edit().putLong("resolvido_ate", previsto).apply()
            anotarAcerto(app, previsto, AcertoAlarme.Resultado.PERDIDO)
            if (a.dias == 0 && a.ativo) Despertador.desligarSemAgendar(app, setOf(a.id))
            if (System.currentTimeMillis() - previsto <= AlarmePerdido.JANELA_MS)
                avisar(app, textoAviso(app, listOf(AlarmePerdido.Toque(a.id, a.hora, a.minuto, previsto))))
        }
        Despertador.agendar(app)
    }

    /** "O despertador das 6:30 não tocou porque a TV estava desligada." (um ou vários) */
    fun textoAviso(ctx: Context, perdidos: List<AlarmePerdido.Toque>): String {
        val horas = AlarmePerdido.juntarHoras(perdidos, ctx.getString(R.string.al_perdido_e))
        val varios = perdidos.map { AlarmePerdido.horaFalada(it.hora, it.minuto) }.distinct().size > 1
        return ctx.getString(if (varios) R.string.al_perdido_varios else R.string.al_perdido_um, horas)
    }

    /**
     * Mostra o aviso por cima de qualquer tela (AvisoTv). Logo depois do boot o serviço de acessibilidade pode ainda
     * não estar ligado: aí tenta de novo a cada 15 s por até 3 min. Tela apagada: o AvisoTv guarda e mostra ao acender.
     */
    private fun avisar(app: Context, texto: String) {
        // Guarda antes de tentar: se a acessibilidade não subir nos 3 min, a próxima conferência (ex.: abrir a HOME)
        // tenta de novo, em vez de o aviso sumir para sempre (o toque já está marcado como resolvido).
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("aviso_pendente", texto).putLong("aviso_em", System.currentTimeMillis()).apply()
        avisando = true
        runCatching { Avisos.enviar(app, Avisos.Tipo.ALARME_PERDIDO, app.getString(R.string.al_titulo), texto) }   // e no celular
        tentarAviso(app, texto, 0)
    }

    private fun tentarAviso(app: Context, texto: String, tentativa: Int) {
        val r = try { TvNotice.show(app, app.getString(R.string.al_titulo), texto, 60, sound = true, keepIfScreenOff = true,
            priority = NaoPerturbe.Tipo.ALARME) }
            catch (e: Exception) { Log.w(TAG, "aviso de alarme perdido: ${e.safeSummary()}"); TvNotice.Result.NO_ACCESSIBILITY }
        if (r == TvNotice.Result.NO_ACCESSIBILITY && tentativa < 12) {
            principal.postDelayed({ tentarAviso(app, texto, tentativa + 1) }, 15_000)
            return
        }
        avisando = false
        if (r != TvNotice.Result.NO_ACCESSIBILITY) {
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // Só apaga se ninguém guardou um aviso mais novo enquanto este tentava.
            if (p.getString("aviso_pendente", null) == texto) p.edit().remove("aviso_pendente").remove("aviso_em").apply()
        }
        Log.i(TAG, "aviso de alarme perdido: ${r.word}")
    }

    /** Um aviso que ficou sem aparecer (acessibilidade demorou mais de 3 min no boot): tenta de novo, por até 24 h. */
    private fun reenviarPendente(app: Context, p: android.content.SharedPreferences) {
        if (avisando) return
        val texto = p.getString("aviso_pendente", null) ?: return
        if (ClockAge.of(p.getLong("aviso_em", 0)) > AVISO_VALIDADE_MS) {
            p.edit().remove("aviso_pendente").remove("aviso_em").apply(); return
        }
        avisando = true
        tentarAviso(app, texto, 12)   // uma tentativa só: a próxima conferência tenta de novo
    }

    // ---------------------------------------------------------------- volume garantido

    /** O que o alarme mudou no volume, para devolver depois. */
    class Volume(val original: Int, val definido: Int?, val tirouMudo: Boolean, val lg: VolumeLg.Mudanca? = null)

    /** Volume FINAL da LG no despertador (escala 0-100 dela), quando há LG pareada. */
    const val CHAVE_VOLUME_LG = "volume_lg_alarme"
    fun volumeLg(ctx: Context): Int = LgNetcast.alvoFixoAlarme(
        ctx.getSharedPreferences(PREFS_DESPERTADOR, Context.MODE_PRIVATE).getInt(CHAVE_VOLUME_LG, LgNetcast.volumeLgInicial(volumeMinimo(ctx))))
    fun definirVolumeLg(ctx: Context, v: Int) =
        ctx.getSharedPreferences(PREFS_DESPERTADOR, Context.MODE_PRIVATE).edit().putInt(CHAVE_VOLUME_LG, LgNetcast.alvoFixoAlarme(v)).apply()

    fun volumeMinimo(ctx: Context): Int =
        ctx.getSharedPreferences(PREFS_DESPERTADOR, Context.MODE_PRIVATE).getInt(CHAVE_VOLUME, VolumeAlarme.PADRAO)

    fun definirVolumeMinimo(ctx: Context, pct: Int) =
        ctx.getSharedPreferences(PREFS_DESPERTADOR, Context.MODE_PRIVATE).edit().putInt(CHAVE_VOLUME, pct).apply()

    /**
     * Ao começar a tocar: tira do mudo (se estiver) e sobe o volume da mídia até o mínimo escolhido. A rampa do alarme
     * continua valendo: ela mexe no volume do PRÓPRIO som (5% a 100%), por cima deste volume da TV.
     * null = não mexeu em nada (mínimo desligado, ou volume fixo: aí quem manda é a TV pelo HDMI-CEC).
     */
    fun subirVolume(ctx: Context, rampaSeg: Int = 0): Volume? {
        // LG pareada (ideia 49): o volume do Android não chega na TV pelo HDMI; a própria LG começa baixo e sobe aos
        // poucos (na [rampaSeg] do alarme) até o volume fixo escolhido ([volumeLg], no máximo 30), em segundo plano.
        val lg = if (VolumeLg.configurado(ctx) && VolumeLg.alarmeLigado(ctx) && volumeLg(ctx) != LgNetcast.NAO_MEXER) VolumeLg.Mudanca().also { m ->
            val app = ctx.applicationContext
            val alvo = volumeLg(ctx)
            Fundo.rodar("Alarme-lg") { VolumeLg.subirAlarme(app, alvo, rampaSeg, m) }
        } else null
        val pct = volumeMinimo(ctx)
        if (pct <= 0) return lg?.let { Volume(-1, null, false, it) }
        val am = ctx.getSystemService(AudioManager::class.java) ?: return lg?.let { Volume(-1, null, false, it) }
        return try {
            val s = AudioManager.STREAM_MUSIC   // o som do alarme sai pela mídia (ver SomAlarme)
            // Tira do mudo ANTES de olhar o volume fixo: com saída fixa (HDMI-CEC) o mudo ainda vale a pena desfazer.
            // Não verificado na TV: se a Sala tem volume fixo, conferir com `dumpsys audio` antes do merge.
            val mudo = am.isStreamMute(s)
            if (mudo) am.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0)
            if (am.isVolumeFixed) {
                Log.i(TAG, "volume fixo nesta saída: não dá para subir${if (mudo) " (tirou do mudo)" else ""}")
                return if (mudo || lg != null) Volume(am.getStreamVolume(s), null, mudo, lg) else null
            }
            val original = am.getStreamVolume(s)
            val alvo = VolumeAlarme.alvo(original, am.getStreamMaxVolume(s), pct)
            if (alvo != null) am.setStreamVolume(s, alvo, 0)
            Log.i(TAG, "volume do alarme: $original -> ${alvo ?: original}${if (mudo) " (tirou do mudo)" else ""}")
            if (alvo == null && !mudo && lg == null) null else Volume(original, alvo, mudo, lg)
        } catch (e: Exception) { Log.w(TAG, "não mexi no volume: ${e.safeSummary()}"); lg?.let { Volume(-1, null, false, it) } }
    }

    /**
     * Ao parar: devolve o volume (se ninguém mexeu durante o alarme) e o mudo, como estavam. [depoisMs] > 0 = devolve
     * só depois desse tempo (o "Bom dia" falando); a regra "ninguém mexeu" é conferida na hora de devolver.
     */
    fun devolverVolume(ctx: Context, v: Volume?, depoisMs: Long = 0) {
        if (v == null) return
        if (depoisMs > 0) {
            // A subida da LG para JÁ: só a devolução espera o "Bom dia". Antes a rampa seguia subindo enquanto a voz
            // falava (Sala, 21/11/2026, Paulo: "o volume continuou a subir conforme a voz anunciava o dia").
            v.lg?.cancelado = true
            val app = ctx.applicationContext
            principal.postDelayed({ devolverVolume(app, v) }, depoisMs)
            return
        }
        v.lg?.let { m -> val app = ctx.applicationContext; Fundo.rodar("Alarme-lg") { VolumeLg.devolverAlarme(app, m) } }
        if (v.original < 0) return   // só a LG mexeu
        val am = ctx.getSystemService(AudioManager::class.java) ?: return
        try {
            val s = AudioManager.STREAM_MUSIC
            VolumeAlarme.devolver(am.getStreamVolume(s), v.definido, v.original)?.let { am.setStreamVolume(s, it, 0) }
            if (v.tirouMudo) am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, 0)
        } catch (e: Exception) { Log.w(TAG, "não devolvi o volume: ${e.safeSummary()}") }
    }
}
