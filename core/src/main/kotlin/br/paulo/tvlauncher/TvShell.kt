package br.paulo.tvlauncher

import android.content.Context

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
    }

    @Volatile var runner: Runner? = null

    /** Roda um comando no shell; null = sem shell ou sem resposta no prazo. */
    fun run(ctx: Context, cmd: String, timeoutMs: Long = 20_000): String? = runner?.run(ctx, cmd, timeoutMs)

    /** Garante o shell e a autocura (na fila do guardião). [evenIfFine] = mesmo sem nada faltando. */
    fun ensure(ctx: Context, reason: String, evenIfFine: Boolean = false) { runner?.ensure(ctx, reason, evenIfFine) }

    /** Confere o shell e cura o que faltar; devolve o que foi consertado, ou null se o shell não respondeu. */
    fun checkAndHeal(ctx: Context, timeoutMs: Long = 90_000): List<String>? = runner?.checkAndHeal(ctx, timeoutMs)
}
