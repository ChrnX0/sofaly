package br.paulo.tvlauncher.family

import br.paulo.tvlauncher.TvAccessibility
import br.paulo.tvlauncher.TvNotice
import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.alarm.HoraDormirTv
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.panel.PainelArmazem
import br.paulo.tvlauncher.player.PlayerArmazem
import br.paulo.tvlauncher.privilege.JanelaNaFrente
import br.paulo.tvlauncher.settings.Extras

/**
 * O lado Android da pausa no modo infantil ([KidsBreak], 01/12/2026): usar X min seguidos, descansar Y.
 *
 * Mesmo jeito do [TempoTelaTv] (tempo de tela por dia): com X ligado, um relógio de 1 min na thread principal do
 * processo do serviço de acessibilidade conta o uso (tela acesa, modo infantil, app que conta na frente). Faltando
 * 2 min, avisa; chegou a pausa, o app da frente volta para a HOME com o aviso e cada app que abrir também (menos os
 * liberados da hora de dormir), até o descanso acabar sozinho. O PIN dos pais (o do painel) pula a pausa em Extras.
 * Quem chama: o serviço de acessibilidade, a cada janela ([janela]), e a ExtrasActivity (linhas e [pular]).
 */
object KidsBreakTv {
    private const val PASSO_MS = 60_000L
    private val principal by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var armado = false
    @Volatile private var ultimoAviso = 0L
    /** O modo infantil mora num arquivo do player (parental.json): lido no máximo a cada 30 s, não a cada janela. */
    @Volatile private var infantilCache = false
    @Volatile private var infantilLidoEm = 0L

    fun usoMin(ctx: Context) = KidsBreak.usoValido(Extras.numero(ctx, KidsBreak.CHAVE_USO, KidsBreak.PADRAO_USO))
    fun descansoMin(ctx: Context) = KidsBreak.descansoValido(Extras.numero(ctx, KidsBreak.CHAVE_DESCANSO, KidsBreak.PADRAO_DESCANSO))

    /** Muda X ([delta] = +1/-1 nos degraus). Ligar ou desligar recomeça a conta. */
    fun mudarUso(ctx: Context, delta: Int) {
        val antes = usoMin(ctx)
        val novo = KidsBreak.proximo(KidsBreak.USOS, antes, delta)
        Extras.definirNumero(ctx, KidsBreak.CHAVE_USO, novo)
        if (antes == 0 || novo == 0) gravar(ctx, KidsBreak.INICIO)
    }

    fun mudarDescanso(ctx: Context, delta: Int) =
        Extras.definirNumero(ctx, KidsBreak.CHAVE_DESCANSO, KidsBreak.proximo(KidsBreak.DESCANSOS, descansoMin(ctx), delta))

    fun estado(ctx: Context): KidsBreak.Estado = KidsBreak.ler(Extras.texto(ctx, KidsBreak.CHAVE_ESTADO)).first
    private fun gravar(ctx: Context, e: KidsBreak.Estado) =
        Extras.definirTexto(ctx, KidsBreak.CHAVE_ESTADO, KidsBreak.escrever(e, SystemClock.elapsedRealtime()))

    fun infantil(ctx: Context): Boolean {
        val agora = SystemClock.elapsedRealtime()
        if (infantilLidoEm == 0L || agora - infantilLidoEm > 30_000L) {
            infantilCache = runCatching { PlayerArmazem.parental(ctx).infantil }.getOrDefault(infantilCache)
            infantilLidoEm = agora
        }
        return infantilCache
    }

    /** Está na pausa agora (X ligado, modo infantil e descansando)? */
    fun descansandoAgora(ctx: Context): Boolean = usoMin(ctx) > 0 && KidsBreak.descansando(estado(ctx)) && infantil(ctx)

    /** Conta na pausa? Regra própria ([KidsBreak.conta]): o nosso player e os jogos contam; a HOME e os ajustes não. */
    private fun conta(ctx: Context, pacote: String?, classe: String?): Boolean = KidsBreak.conta(pacote, classe,
        setOf(br.paulo.tvlauncher.AppIdentity.NEW_PACKAGE, br.paulo.tvlauncher.AppIdentity.LEGACY_PACKAGE),
        br.paulo.tvlauncher.alarm.HoraDormir.ESSENCIAIS, HoraDormirTv.permitidos(ctx))

    /** Uma janela de [pacote] ([classe] = a Activity) apareceu: arma o relógio e, na pausa, fecha o app que conta. */
    fun janela(servico: AccessibilityService, pacote: CharSequence?, classe: CharSequence? = null) {
        if (usoMin(servico) == 0) return
        armar(servico)
        if (!descansandoAgora(servico)) return
        // Põe a conta em dia antes de fechar: depois do sono profundo (o postDelayed para junto) ou de o processo
        // voltar, o relógio de 1 min ainda não andou e o descanso gravado está velho; sem isto, a TV prenderia a
        // criança na HOME até 1 min depois do fim. O tique usa o tempo desde a marca, então chamar fora de hora é exato.
        val marca = KidsBreak.ler(Extras.texto(servico, KidsBreak.CHAVE_ESTADO)).second
        if (KidsBreak.passoDesde(marca, SystemClock.elapsedRealtime()) > 5_000L) {
            tique(servico.applicationContext)
            if (!descansandoAgora(servico)) return
        }
        fecharNaPausa(servico, pacote?.toString(), classe?.toString())
    }

    private fun fecharNaPausa(servico: AccessibilityService, pacote: String?, classe: String?) {
        if (!conta(servico, pacote, classe)) return
        servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        val agora = SystemClock.elapsedRealtime()
        if (agora - ultimoAviso > 10_000) {
            ultimoAviso = agora
            avisar(servico, servico.getString(R.string.kids_break_now, KidsBreak.minutosDescanso(estado(servico))))
        }
    }

    private fun avisar(ctx: Context, texto: String) =
        TvNotice.show(ctx, ctx.getString(R.string.kids_break_title), texto, 8, sound = false, keepIfScreenOff = false,
            priority = NaoPerturbe.Tipo.REGRA)

    private fun armar(ctx: Context) {
        if (armado) return
        armado = true
        val app = ctx.applicationContext
        // Processo novo (atualização, REINICIAR, falta de memória): a marca gravada é de antes da parada. Sem isto, o 1º
        // tique via um passo de dezenas de minutos e contava tudo como "a TV dormiu" = descanso, zerando o uso e pulando a
        // pausa (revisão do #797). Com a tela acesa, o processo parado não foi descanso: só renova a marca.
        val (antes, marca) = KidsBreak.ler(Extras.texto(app, KidsBreak.CHAVE_ESTADO))
        val acesa = app.getSystemService(PowerManager::class.java)?.isInteractive ?: false
        if (!KidsBreak.reiniciou(marca, SystemClock.elapsedRealtime()) && acesa &&
            KidsBreak.passoDesde(marca, SystemClock.elapsedRealtime()) > KidsBreak.MAX_PASSO_MS) gravar(app, antes)
        principal.postDelayed(object : Runnable {
            override fun run() {
                if (usoMin(app) == 0) { armado = false; return }
                tique(app)
                principal.postDelayed(this, PASSO_MS)
            }
        }, PASSO_MS)
    }

    private fun tique(app: Context) {
        val (lido, marca) = KidsBreak.ler(Extras.texto(app, KidsBreak.CHAVE_ESTADO))
        // A TV reiniciou: o uso da véspera não vem junto; a pausa em curso continua ([KidsBreak.depoisDeReiniciar]).
        val antes = if (KidsBreak.reiniciou(marca, SystemClock.elapsedRealtime())) KidsBreak.depoisDeReiniciar(lido) else lido
        // O tempo desde o último tique gravado (elapsedRealtime: não volta e ignora o relógio da TV). Depois de um
        // sono profundo vem grande (a TV dormiu = descansou); depois de reiniciar a TV, 0.
        val passo = KidsBreak.passoDesde(marca, SystemClock.elapsedRealtime())
        val acesa = app.getSystemService(PowerManager::class.java)?.isInteractive ?: false
        val pacote = JanelaNaFrente.pacote
        val classe = JanelaNaFrente.classe
        val infantil = infantil(app)
        val usando = acesa && infantil && conta(app, pacote, classe)
        val p = KidsBreak.tique(antes, passo, acesa, usando, usoMin(app), descansoMin(app))
        gravar(app, p.estado)
        if (!infantil) return   // fora do modo infantil a conta segue (a tela apagada ainda zera), mas sem avisos
        when (p.evento) {
            KidsBreak.Evento.AVISAR -> avisar(app, app.getString(R.string.kids_break_2min))
            KidsBreak.Evento.DESCANSAR -> {
                ultimoAviso = SystemClock.elapsedRealtime()
                avisar(app, app.getString(R.string.kids_break_now, KidsBreak.minutosDescanso(p.estado)))
                val servico = TvAccessibility.service
                if (servico != null && conta(app, pacote, classe))
                    servico.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            }
            KidsBreak.Evento.LIBERAR -> avisar(app, app.getString(R.string.kids_break_over))
            KidsBreak.Evento.NADA -> {}
        }
    }

    /**
     * Pula a pausa de agora com o PIN dos pais (o do painel; o das crianças não vale), com as mesmas tentativas das
     * Configurações. Sem PIN definido não há o que pedir (como as outras regras da família): pula direto.
     * [aoFim] recebe true se pulou.
     */
    fun pular(act: Activity, aoFim: (Boolean) -> Unit) {
        if (!KidsBreak.descansando(estado(act))) { aoFim(false); return }
        val fazer = {
            gravar(act, KidsBreak.pular())
            TvNotice.quick(act, act.getString(R.string.kids_break_title), act.getString(R.string.kids_break_skipped), 5)
            aoFim(true)
        }
        if (!PainelArmazem.temPin(act)) { fazer(); return }
        PerfilCriancaTv.pedirPinPais(act, act.getString(R.string.kids_break_pin)) { certo -> if (certo) fazer() else aoFim(false) }
    }
}
