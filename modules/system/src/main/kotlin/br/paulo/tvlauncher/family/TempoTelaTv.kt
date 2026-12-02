package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvNotice
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.settings.Extras
import java.util.Calendar

/**
 * Tempo de tela por dia (ideia 33; regras em [TempoTela], Familia.kt). Com a chave [Extras.Chave.TEMPO_TELA] ligada, um
 * relógio de 1 min (na thread principal do processo do serviço de acessibilidade) soma o tempo com a tela acesa e um app
 * que conta na frente ([ViewingFront], a mesma frente da pausa infantil). Faltando 5 min, avisa; acabou, o app da frente
 * volta para a HOME com aviso, e cada app que abrir também (menos os liberados da hora de dormir). Quem chama: o serviço
 * de acessibilidade, a cada janela ([janela]) e quando (re)conecta ([aoConectar]).
 */
object TempoTelaTv {
    private const val PASSO_MS = 60_000L
    private val principal by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var armado = false
    @Volatile private var ultimoTique = 0L
    @Volatile private var ultimoAviso = 0L

    /** A hora do sistema e o elapsedRealtime da última vez que valeram ([TempoTela.horaDaConta]). 0 = ainda não viu. */
    @Volatile private var refParede = 0L
    @Volatile private var refElapsed = 0L

    /**
     * O dia da conta (AAAAMMDD). Com a hora manual, mudar a data na TV não vira o dia (caça 02/12/2026: zerava o "usado
     * hoje"); a meia-noite de verdade, pelo elapsedRealtime, vira.
     */
    private fun hoje(ctx: Context): Int {
        val parede = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val automatica = horaAutomatica(ctx)
        if (automatica || refParede == 0L) { refParede = parede; refElapsed = elapsed }
        val t = TempoTela.horaDaConta(automatica, parede, elapsed, refParede, refElapsed)
        return Calendar.getInstance().apply { timeInMillis = t }
            .let { it.get(Calendar.YEAR) * 10000 + (it.get(Calendar.MONTH) + 1) * 100 + it.get(Calendar.DAY_OF_MONTH) }
    }

    /** A hora do sistema vem da rede (ou o dono a travou assim, TravaRelogio)? Lida das Configurações, sem dono. */
    private fun horaAutomatica(ctx: Context): Boolean = runCatching {
        android.provider.Settings.Global.getInt(ctx.contentResolver, android.provider.Settings.Global.AUTO_TIME, 1) == 1
    }.getOrDefault(true)

    fun cota(ctx: Context) = Extras.numero(ctx, TempoTela.CHAVE_COTA, TempoTela.PADRAO_COTA).coerceIn(TempoTela.MIN_COTA, TempoTela.MAX_COTA)
    fun definirCota(ctx: Context, min: Int) = Extras.definirNumero(ctx, TempoTela.CHAVE_COTA, min.coerceIn(TempoTela.MIN_COTA, TempoTela.MAX_COTA))
    private fun estado(ctx: Context) = TempoTela.ler(Extras.texto(ctx, TempoTela.CHAVE_ESTADO))
    private fun gravar(ctx: Context, e: TempoTela.Estado) = Extras.definirTexto(ctx, TempoTela.CHAVE_ESTADO, TempoTela.escrever(e))

    fun restanteMs(ctx: Context): Long = TempoTela.restanteMs(estado(ctx), hoje(ctx), cota(ctx))

    /** Mais [TempoTela.EXTRA_MIN] minutos só hoje (a tela pede o PIN antes). */
    fun darMais(ctx: Context) = gravar(ctx, TempoTela.darMais(estado(ctx), hoje(ctx)))

    private fun valendo(ctx: Context) = Extras.ligado(ctx, Extras.Chave.TEMPO_TELA)

    /**
     * Uma janela apareceu (a frente já anotada no [ViewingFront] pelo serviço): arma o relógio e, se a cota de hoje
     * acabou, fecha o app da frente. A frente, não o pacote do evento: o teclado ou a voz por cima não contam.
     */
    fun janela(servico: AccessibilityService) {
        if (!valendo(servico)) return
        armar(servico)
        val (pacote, classe) = ViewingFront.atual()
        fecharSeAcabou(servico, pacote, classe)
    }

    /**
     * O serviço de acessibilidade (re)conectou: o processo acabou de subir (atualização, REINICIAR, falta de memória).
     * Arma já e confere o app da tela: sem janela nova, o que estava tocando não contava nem fechava (caça 02/12/2026).
     * A frente já foi semeada pelo KidsBreakTv.aoConectar, chamado antes.
     */
    fun aoConectar(servico: AccessibilityService) {
        if (!valendo(servico)) return
        armar(servico)
        val (pacote, classe) = ViewingFront.atual()
        fecharSeAcabou(servico, pacote, classe)
    }

    private fun fecharSeAcabou(servico: AccessibilityService, pacote: String?, classe: String?) {
        if (!TempoTela.conta(pacote, HoraDormirTv.permitidos(servico), classe)) return
        if (!TempoTela.acabou(estado(servico), hoje(servico), cota(servico))) return
        servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        val agora = SystemClock.elapsedRealtime()
        if (agora - ultimoAviso > 10_000) {
            ultimoAviso = agora
            TvNotice.show(servico, servico.getString(R.string.tela_titulo), servico.getString(R.string.tela_acabou), 8,
                sound = false, keepIfScreenOff = false, priority = NaoPerturbe.Tipo.REGRA)
        }
    }

    private fun armar(ctx: Context) {
        if (armado) return
        armado = true
        ultimoTique = SystemClock.elapsedRealtime()
        val app = ctx.applicationContext
        principal.postDelayed(object : Runnable {
            override fun run() {
                if (!valendo(app)) { armado = false; return }
                tique(app)
                principal.postDelayed(this, PASSO_MS)
            }
        }, PASSO_MS)
    }

    private fun tique(app: Context) {
        val agora = SystemClock.elapsedRealtime()
        val passo = agora - ultimoTique
        ultimoTique = agora
        val acesa = app.getSystemService(PowerManager::class.java)?.isInteractive ?: false
        val (pacote, classe) = ViewingFront.atual()
        if (!acesa || !TempoTela.conta(pacote, HoraDormirTv.permitidos(app), classe)) return
        val antes = estado(app)
        val dia = hoje(app)
        val restAntes = TempoTela.restanteMs(antes, dia, cota(app))
        val depois = TempoTela.somar(antes, dia, passo)
        gravar(app, depois)
        val restDepois = TempoTela.restanteMs(depois, dia, cota(app))
        if (TempoTela.cruzouAviso(restAntes, restDepois))
            TvNotice.show(app, app.getString(R.string.tela_titulo), app.getString(R.string.tela_5min), 8, sound = false, keepIfScreenOff = false,
                priority = NaoPerturbe.Tipo.REGRA)
        if (restDepois == 0L) TvAccessibility.service?.let { fecharSeAcabou(it, pacote, classe) }
    }
}
