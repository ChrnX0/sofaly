package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.ClockAge
import br.paulo.tvlauncher.TvNotice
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

    private fun agoraMin(): Int = Calendar.getInstance().let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
    private fun diaHoje(): Int = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) - 1   // 0 = domingo

    /** Os 7 dias (null = segue o padrão de [inicio]/[fim]). */
    fun dias(ctx: Context) = HoraDormir.lerDias(Extras.texto(ctx, HoraDormir.CHAVE_DIAS))
    fun definirDias(ctx: Context, dias: List<HoraDormir.Janela?>) = Extras.definirTexto(ctx, HoraDormir.CHAVE_DIAS, HoraDormir.escreverDias(dias))
    private fun padrao(ctx: Context) = HoraDormir.Janela(inicio(ctx), fim(ctx))

    /** Dentro do horário agora (sem olhar a chave), já com o horário de cada dia. */
    fun noHorario(ctx: Context): Boolean = HoraDormir.dentroNoDia(diaHoje(), agoraMin(), dias(ctx), padrao(ctx))

    fun inicio(ctx: Context) = Extras.numero(ctx, HoraDormir.CHAVE_INICIO, HoraDormir.PADRAO_INICIO)
    fun fim(ctx: Context) = Extras.numero(ctx, HoraDormir.CHAVE_FIM, HoraDormir.PADRAO_FIM)
    fun teto(ctx: Context) = Extras.numero(ctx, HoraDormir.CHAVE_TETO, HoraDormir.PADRAO_TETO)
    fun permitidos(ctx: Context) = HoraDormir.lerPermitidos(Extras.texto(ctx, HoraDormir.CHAVE_PERMITIDOS))

    /** Agora é hora de dormir (chave ligada e dentro do horário)? */
    fun valendo(ctx: Context): Boolean =
        Extras.ligado(ctx, Extras.Chave.HORA_DORMIR) && noHorario(ctx)

    /**
     * Uma janela de [pacote] ([classe] = a tela, quando o evento diz) apareceu: se não pode agora, volta para a HOME e
     * avisa (no máximo 1 aviso a cada 10 s). No nosso pacote só as telas de assistir fecham ([HoraDormir.barra]).
     */
    fun janela(servico: AccessibilityService, pacote: CharSequence?, classe: CharSequence? = null) {
        armarVigiaLg(servico)
        val p = pacote?.toString() ?: return
        if (!valendo(servico) || !HoraDormir.barra(p, classe?.toString(), permitidos(servico))) return
        // O teclado escolhido na TV (pode não ser o do Google): a janela dele aparece com o pacote dele, por cima do app.
        if (p == tecladoAtual(servico)) return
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
