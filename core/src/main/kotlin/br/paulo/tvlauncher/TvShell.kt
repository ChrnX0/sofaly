package br.paulo.tvlauncher

import android.content.Context
import java.io.OutputStream

/**
 * O shell próprio (uid 2000) visto de fora do app (refatoração G, 30/11/2026). Quem roda de verdade é o GuardiaoShizuku,
 * a fila única do adb, que mora no :app; os módulos de área pedem por aqui. O LauncherApp liga o [runner] na partida
 * (CoreHooks). Sem ele (testes JVM, processo sem o app) não há shell: [run] devolve null, como numa TV sem pareamento.
 */
object TvShell {
    /** Quem roda os comandos (o GuardiaoShizuku). */
    interface Runner {
        fun run(ctx: Context, cmd: String, timeoutMs: Long): String?
        fun ensure(ctx: Context, reason: String, evenIfFine: Boolean)
        fun checkAndHeal(ctx: Context, timeoutMs: Long): List<String>?
        /** Começa a vigiar o shell (Wi-Fi que volta, relógio a cada 10 min). Padrão: nada, como numa TV sem shell. */
        fun watch(ctx: Context) {}
    }

    @Volatile var runner: Runner? = null

    /** Roda um comando no shell; null = sem shell ou sem resposta no prazo. */
    fun run(ctx: Context, cmd: String, timeoutMs: Long = 20_000): String? = runner?.run(ctx, cmd, timeoutMs)

    /** Garante o shell e a autocura (na fila do guardião). [evenIfFine] = mesmo sem nada faltando. */
    fun ensure(ctx: Context, reason: String, evenIfFine: Boolean = false) { runner?.ensure(ctx, reason, evenIfFine) }

    /** Confere o shell e cura o que faltar; devolve o que foi consertado, ou null se o shell não respondeu. */
    fun checkAndHeal(ctx: Context, timeoutMs: Long = 90_000): List<String>? = runner?.checkAndHeal(ctx, timeoutMs)

    /** Liga o vigia do shell (GuardiaoShizuku.vigiar): reconecta sozinho quando o Wi-Fi volta e confere de tempos em tempos. */
    fun watch(ctx: Context) { runner?.watch(ctx) }

    /**
     * A tela ao vivo pelo adb (VideoAoVivo, no :app: o screenrecord em H.264, quadro a quadro). Ligado no CoreHooks.
     * Devolve null se transmitiu, ou o motivo de não ter começado.
     */
    @Volatile var screenStream: ((ctx: Context, out: OutputStream, stop: () -> Boolean) -> String?)? = null

    /** Transmite a tela para [out] até acabar ou [stop] dizer chega (bloqueia). Sem o app ligado, não há shell. */
    fun streamScreen(ctx: Context, out: OutputStream, stop: () -> Boolean): String? {
        val s = screenStream ?: return "o shell próprio não conectou"
        return s(ctx, out, stop)
    }

    /**
     * Parear a depuração sem fio pela própria TV (PareamentoNaTv, no :app: a janela que lê o código na tela pela
     * acessibilidade). Ligado no CoreHooks.
     */
    @Volatile var pairing: ((Context) -> Boolean)? = null

    /** Começa o pareamento; false = sem o serviço de acessibilidade (ou sem o app ligado). */
    fun startPairing(ctx: Context): Boolean = pairing?.invoke(ctx) ?: false

    /**
     * Parear de novo sozinho quando o shell cai (AutoPairing, no :app), para o vigia do acesso e a batida de conserto da
     * Sofy. Ligado no CoreHooks; sem ele (testes JVM): não está tentando, não tenta e não há motivo a mostrar.
     */
    interface AutoPair {
        /** O aviso de "acesso caiu" espera enquanto ainda dá para consertar sozinho. */
        fun stillTrying(ctx: Context): Boolean
        /** Tenta agora, se a regra deixar; true = começou uma tentativa. */
        fun maybe(ctx: Context, shellDownForMs: Long?): Boolean
        /** O último motivo de não tentar. */
        fun lastWhy(): String
        /** Quando o motivo de [lastWhy] passa (relógio de parede; 0 = não depende da hora). */
        fun lastUntil(): Long
    }

    @Volatile var autoPair: AutoPair? = null

    fun autoPairStillTrying(ctx: Context): Boolean = autoPair?.stillTrying(ctx) ?: false
    fun autoPairMaybe(ctx: Context, shellDownForMs: Long?): Boolean = autoPair?.maybe(ctx, shellDownForMs) ?: false
    val autoPairLastWhy: String get() = autoPair?.lastWhy() ?: ""
    val autoPairLastUntil: Long get() = autoPair?.lastUntil() ?: 0L
}
