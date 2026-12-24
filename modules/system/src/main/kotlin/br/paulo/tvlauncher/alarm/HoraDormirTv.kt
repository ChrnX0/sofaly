package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TimeText
import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvActions
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.TvScreensaver
import br.paulo.tvlauncher.family.TempoTela
import br.paulo.tvlauncher.family.ViewingFront
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.network.LgNetcast
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.settings.Extras
import java.util.Calendar

/**
 * Hora de dormir das crianças (10/11/2026, 2ª leva das ideias): com a chave [Extras.Chave.HORA_DORMIR] ligada, no
 * horário escolhido (padrão 21:00 às 06:30) só os apps da lista abrem (e os essenciais, ver [HoraDormir.ESSENCIAIS]) e o
 * volume não passa do teto. Quem chama: o serviço de acessibilidade (janela nova e tecla). Desligar pede o PIN do painel.
 *
 * Quem já está assistindo (24/12/2026): antes a regra só olhava janela nova, e o filme aberto às 20:59 seguia a noite
 * toda. Um relógio ([tique], na virada de cada minuto, como o do tempo de tela por dia) avisa 5 min antes e, na hora,
 * pausa e volta para a HOME. O adulto dá mais tempo com o PIN em Extras ([darMais]): isso adia só o fechar dos apps; o
 * teto do volume segue o horário.
 */
object HoraDormirTv {
    @Volatile private var ultimoAviso = 0L
    @Volatile private var vigiaLg = false
    /** A última pergunta da vigia à LG (elapsedRealtime; 0 = nenhuma), se ela respondeu e se uma está em andamento. */
    @Volatile private var ultimaPergunta = 0L
    @Volatile private var lgRespondeu = false
    private val perguntando = java.util.concurrent.atomic.AtomicBoolean(false)
    private val principal by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private const val VIGIA_LG_MS = LgNetcast.VIGIA_TETO_MS

    /** O relógio de quem já está assistindo ([tique]) está andando? E o começo já avisado, para avisar uma vez só. */
    @Volatile private var armado = false
    @Volatile private var avisadoPara = 0L
    private const val MINUTO_MS = 60_000L

    /** A hora do sistema. Só os testes trocam, para andar com o relógio e mudá-lo de propósito. */
    @androidx.annotation.VisibleForTesting @Volatile var relogio: () -> Long = System::currentTimeMillis
    private fun agoraMs(): Long = relogio()

    private fun em(t: Long) = Calendar.getInstance().apply { timeInMillis = t }
    private fun minutoDe(c: Calendar): Int = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
    private fun diaDe(c: Calendar): Int = c.get(Calendar.DAY_OF_WEEK) - 1   // 0 = domingo
    private fun agoraMin(): Int = minutoDe(em(agoraMs()))

    /** Os 7 dias (null = segue o padrão de [inicio]/[fim]). */
    fun dias(ctx: Context) = HoraDormir.lerDias(Extras.texto(ctx, HoraDormir.CHAVE_DIAS))
    fun definirDias(ctx: Context, dias: List<HoraDormir.Janela?>) = Extras.definirTexto(ctx, HoraDormir.CHAVE_DIAS, HoraDormir.escreverDias(dias))
    private fun padrao(ctx: Context) = HoraDormir.Janela(inicio(ctx), fim(ctx))

    /** Dentro do horário agora (sem olhar a chave), já com o horário de cada dia. */
    fun noHorario(ctx: Context): Boolean = em(agoraMs()).let { HoraDormir.dentroNoDia(diaDe(it), minutoDe(it), dias(ctx), padrao(ctx)) }

    fun inicio(ctx: Context) = Extras.numero(ctx, HoraDormir.CHAVE_INICIO, HoraDormir.PADRAO_INICIO)
    fun fim(ctx: Context) = Extras.numero(ctx, HoraDormir.CHAVE_FIM, HoraDormir.PADRAO_FIM)
    fun teto(ctx: Context) = Extras.numero(ctx, HoraDormir.CHAVE_TETO, HoraDormir.PADRAO_TETO)
    fun permitidos(ctx: Context) = HoraDormir.lerPermitidos(Extras.texto(ctx, HoraDormir.CHAVE_PERMITIDOS))

    /** Agora é hora de dormir (chave ligada e dentro do horário)? */
    fun valendo(ctx: Context): Boolean =
        Extras.ligado(ctx, Extras.Chave.HORA_DORMIR) && noHorario(ctx)

    private fun liberacao(ctx: Context) = HoraDormir.lerLiberacao(Extras.texto(ctx, HoraDormir.CHAVE_LIBERADO))

    /** O dia (AAAAMMDD) em que começa a hora de dormir que vale em [t], ou null se em [t] não é hora de dormir. */
    private fun diaDaJanela(ctx: Context, t: Long): Int? {
        val c = em(t)
        val d = HoraDormir.diaDaJanela(diaDe(c), minutoDe(c), dias(ctx), padrao(ctx)) ?: return null
        c.add(Calendar.DAY_OF_MONTH, d)
        return data(c)
    }

    private fun data(c: Calendar): Int = c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)

    /** Os apps fora da lista estão barrados em [t]? O horário, menos o tempo a mais dado pelo adulto. Não olha a chave. */
    private fun barraEm(ctx: Context, t: Long): Boolean {
        val dia = diaDaJanela(ctx, t) ?: return false
        return !HoraDormir.liberado(liberacao(ctx), dia, t, SystemClock.elapsedRealtime() + (t - agoraMs()))
    }

    /** Barrando agora: chave ligada, no horário e sem tempo a mais. */
    fun barrando(ctx: Context): Boolean = Extras.ligado(ctx, Extras.Chave.HORA_DORMIR) && barraEm(ctx, agoraMs())

    /** A hora de dormir de agora ou a que começa nas próximas 24 h: o dia dela (AAAAMMDD) e a hora em que começa. */
    private fun proxima(ctx: Context, agora: Long): Pair<Int, Long>? {
        diaDaJanela(ctx, agora)?.let { return it to agora }
        for (d in 0..1) {
            val c = em(agora).apply { add(Calendar.DAY_OF_MONTH, d) }
            val j = HoraDormir.doDia(diaDe(c), dias(ctx), padrao(ctx))
            if (j.inicio == j.fim) continue
            c.set(Calendar.HOUR_OF_DAY, j.inicio / 60); c.set(Calendar.MINUTE, j.inicio % 60)
            c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0)
            if (c.timeInMillis > agora && c.timeInMillis - agora <= 24 * 60 * MINUTO_MS) return data(c) to c.timeInMillis
        }
        return null
    }

    /** Até quando o adulto liberou a hora de dormir de agora (ou a próxima), ou null se não há tempo a mais valendo. */
    fun liberadoAte(ctx: Context): Long? {
        val agora = agoraMs()
        val (dia, comeco) = proxima(ctx, agora) ?: return null
        val l = liberacao(ctx) ?: return null
        return l.ate.takeIf { HoraDormir.liberado(l, dia, comeco, SystemClock.elapsedRealtime() + (comeco - agora)) }
    }

    /**
     * Mais [TempoTela.EXTRA_MIN] minutos nesta hora de dormir (a tela pede o PIN antes). Dado antes do horário, conta a
     * partir do começo dele (às 20:57, libera até 21:30, não até 21:27); já dentro, a partir de agora; repetir soma.
     * Devolve até quando ficou liberado; null = não há hora de dormir nas próximas 24 h (dia livre).
     */
    fun darMais(ctx: Context): Long? {
        val agora = agoraMs()
        val (dia, comeco) = proxima(ctx, agora) ?: return null
        val ate = (liberadoAte(ctx) ?: comeco) + TempoTela.EXTRA_MIN * MINUTO_MS
        val ligada = if (comeco > agora) 0L else SystemClock.elapsedRealtime() + (ate - agora)
        Extras.definirTexto(ctx, HoraDormir.CHAVE_LIBERADO, HoraDormir.escreverLiberacao(HoraDormir.Liberacao(dia, ate, ligada)))
        return ate
    }

    /**
     * Uma janela de [pacote] ([classe] = a tela, quando o evento diz) apareceu: se não pode agora, volta para a HOME e
     * avisa (no máximo 1 aviso a cada 10 s). No nosso pacote só as telas de assistir fecham ([HoraDormir.barra]).
     * [pausar] = o app já estava aberto (o relógio da TV mudou): pausa também o que ele toca.
     */
    fun janela(servico: AccessibilityService, pacote: CharSequence?, classe: CharSequence? = null, pausar: Boolean = false) {
        armarVigiaLg(servico)
        armar(servico)
        fecharSeBarrado(servico, pacote?.toString(), classe?.toString(), pausar)
    }

    /**
     * O serviço de acessibilidade (re)conectou: o processo acabou de subir. Arma o relógio e confere o app da tela sem
     * esperar janela nova. A frente já foi semeada pelo KidsBreakTv.aoConectar, chamado antes.
     */
    fun aoConectar(servico: AccessibilityService) {
        armar(servico)
        val (pacote, classe) = ViewingFront.atual()
        if (telaAcesa(servico)) fecharSeBarrado(servico, pacote, classe, pausar = true)
    }

    /**
     * A chave mudou (na TV, no painel, ou pela troca de perfil, que pode vir da agenda com o filme rodando): se ligou,
     * o relógio volta a andar e confere já.
     */
    fun aoMudarChave() = principal.post { TvAccessibility.service?.let { aoConectar(it) } }

    private fun telaAcesa(ctx: Context) = ctx.getSystemService(android.os.PowerManager::class.java)?.isInteractive ?: false

    private fun armar(ctx: Context) {
        if (armado || !Extras.ligado(ctx, Extras.Chave.HORA_DORMIR)) return
        armado = true
        val app = ctx.applicationContext
        principal.postDelayed(object : Runnable {
            override fun run() {
                if (!Extras.ligado(app, Extras.Chave.HORA_DORMIR)) { armado = false; return }
                tique(app)
                principal.postDelayed(this, ateOMinuto())
            }
        }, ateOMinuto())
    }

    /** Quanto falta para a virada do minuto: 21:00 fecha às 21:00, não até 1 min depois. */
    private fun ateOMinuto(): Long = MINUTO_MS - Math.floorMod(agoraMs(), MINUTO_MS)

    /** Uma vez por minuto, só com a tela acesa: fecha o app da frente se já é hora, ou avisa que está chegando. */
    private fun tique(app: Context) {
        if (!telaAcesa(app)) return
        val (pacote, classe) = ViewingFront.atual()
        if (barrando(app)) { TvAccessibility.service?.let { fecharSeBarrado(it, pacote, classe, pausar = true) }; return }
        if (!HoraDormir.barra(pacote, classe, permitidos(app)) || TvScreensaver.isOpen()) return
        val agora = agoraMs().let { it - Math.floorMod(it, MINUTO_MS) }
        val comeco = (1..HoraDormir.AVISO_ANTES_MIN).map { agora + it * MINUTO_MS }.firstOrNull { barraEm(app, it) } ?: return
        if (comeco == avisadoPara) return
        avisadoPara = comeco
        TvNotice.show(app, app.getString(R.string.dormir_titulo), app.getString(R.string.col_sleep_at, TimeText.clock(comeco)), 8,
            sound = false, keepIfScreenOff = false, priority = NaoPerturbe.Tipo.REGRA)
    }

    private fun fecharSeBarrado(servico: AccessibilityService, p: String?, classe: String?, pausar: Boolean) {
        if (p == null || !barrando(servico) || !HoraDormir.barra(p, classe, permitidos(servico))) return
        // O teclado escolhido na TV (pode não ser o do Google): a janela dele aparece com o pacote dele, por cima do app.
        if (p == tecladoAtual(servico)) return
        if (pausar) TvActions.pauseApp(servico.applicationContext, p)
        // O nosso descanso por cima do app: voltar para a HOME o fecharia e acenderia a TV. Quando ele sair, o próximo tique fecha.
        if (pausar && TvScreensaver.isOpen()) return
        servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        val agora = SystemClock.elapsedRealtime()
        if (ClockAge.of(ultimoAviso, agora) > 10_000) {
            ultimoAviso = agora
            TvNotice.show(servico, servico.getString(R.string.dormir_titulo), servico.getString(R.string.dormir_texto), 8,
                sound = false, keepIfScreenOff = false, priority = NaoPerturbe.Tipo.REGRA)
        }
    }

    /** Pacote do teclado em uso ("pacote/classe" nas configurações; fica só a parte antes da "/"). */
    private fun tecladoAtual(ctx: Context): String? = try {
        android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.substringBefore('/')
    } catch (e: Exception) { null }

    /**
     * O teto de agora, em %: a hora de dormir das crianças manda; fora dela, o teto da noite que a Sofy propôs e a pessoa
     * aceitou (ideia 21, 23 h às 6 h). null = sem teto.
     */
    fun tetoAgora(ctx: Context): Int? =
        if (valendo(ctx)) teto(ctx) else br.paulo.tvlauncher.observer.SofyHabitsTv.ceilingNow(ctx, agoraMin())

    private fun algumTeto(ctx: Context) = Extras.ligado(ctx, Extras.Chave.HORA_DORMIR) ||
        Extras.numero(ctx, br.paulo.tvlauncher.observer.SofyHabitsTv.KEY_NIGHT_CEILING, 0) > 0

    /** VOLUME + na hora de dormir (ou no teto da noite): engole a tecla se passaria do teto (true = tecla usada). */
    fun tecla(ctx: Context, e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_UP) return false
        val teto = tetoAgora(ctx) ?: return false
        armarVigiaLg(ctx)
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        val atual = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (!HoraDormir.passaDoTeto(atual, max, teto)) return false
        // Se já passou do teto (alguém subiu antes do horário), desce até ele.
        val limite = max * teto.coerceIn(0, 100) / 100
        if (e.action == KeyEvent.ACTION_DOWN && atual > limite) am.setStreamVolume(AudioManager.STREAM_MUSIC, limite, 0)
        return true
    }

    /**
     * Teto do volume na LG pareada ([VolumeLg], ideia 49). O controle manda o volume direto para a LG por infravermelho,
     * sem passar pelo Android, então não há tecla para engolir: a cada [VIGIA_LG_MS], dentro do horário, lê o volume da
     * LG e baixa até o teto. Armada pela janela e pela tecla; para sozinha se a chave desligar ou a LG for esquecida.
     */
    private fun armarVigiaLg(ctx: Context) {
        if (vigiaLg || !algumTeto(ctx) || !VolumeLg.configurado(ctx)) return
        vigiaLg = true
        val app = ctx.applicationContext
        principal.post(object : Runnable {
            override fun run() {
                if (!algumTeto(app) || !VolumeLg.configurado(app)) { vigiaLg = false; return }
                val t = if (Extras.ligado(app, Extras.Chave.HORA_DORMIR) && noHorario(app)) teto(app)
                    else br.paulo.tvlauncher.observer.SofyHabitsTv.ceilingNow(app, agoraMin())
                val agora = SystemClock.elapsedRealtime()
                val acesa = app.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false
                // Tela apagada e LG desligada: pergunta só de 5 em 5 min (LgNetcast.perguntarTetoAgora). Uma pergunta
                // por vez: com a LG fora do ar cada uma espera o tempo esgotar, e elas não podem se empilhar.
                if (t != null && LgNetcast.perguntarTetoAgora(acesa, lgRespondeu, if (ultimaPergunta == 0L) Long.MAX_VALUE else agora - ultimaPergunta) &&
                    perguntando.compareAndSet(false, true)) {
                    ultimaPergunta = agora
                    Fundo.rodar("HoraDormir-lg") {
                        try { lgRespondeu = VolumeLg.baixarAte(app, LgNetcast.nivelDaPorcentagem(t)) != null } finally { perguntando.set(false) }
                    }
                }
                principal.postDelayed(this, VIGIA_LG_MS)
            }
        })
    }
}
