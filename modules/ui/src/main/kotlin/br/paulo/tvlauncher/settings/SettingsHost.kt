package br.paulo.tvlauncher.settings

import android.content.Context
import br.paulo.tvlauncher.privilege.RegrasDono
import br.paulo.tvlauncher.privilege.RegrasEmprestimo

/**
 * O que as Configurações pedem ao que mora no :app (refatoração G, fase C, 02/12/2026): o shell e o Device Owner
 * emprestados (ShizukuEmbutido e DonoEmprestado, presos às bibliotecas do Shizuku e do Dhizuku) e o jeito da HOME
 * parada (HomeDimmer). Ligado no CoreHooks; sem ligar (testes JVM), responde como uma TV com tudo isso desligado.
 * O painel web (PainelWeb) e o "Trazer de outra TV" (MudarDeTv) moram no :ui e as Configurações chamam direto; o
 * pareamento pela TV é o TvShell.startPairing.
 */
object SettingsHost {
    interface Host {
        fun shellLendingMode(ctx: Context): RegrasEmprestimo.Modo
        fun setShellLendingMode(ctx: Context, mode: RegrasEmprestimo.Modo)
        fun shellLendingStopped(ctx: Context): RegrasEmprestimo.Parado
        fun ownerLendingOn(ctx: Context): Boolean
        fun setOwnerLending(ctx: Context, on: Boolean)
        fun ownerLendingStopped(ctx: Context): RegrasDono.Parado
        fun homeDims(ctx: Context): Boolean
        fun setHomeDims(ctx: Context, dim: Boolean)
    }

    @Volatile var host: Host? = null

    /** Emprestar o shell (Shizuku embutido): o modo, mudar o modo e por que está parado. */
    fun shellLendingMode(ctx: Context): RegrasEmprestimo.Modo = host?.shellLendingMode(ctx) ?: RegrasEmprestimo.Modo.DESLIGADO
    fun setShellLendingMode(ctx: Context, mode: RegrasEmprestimo.Modo) { host?.setShellLendingMode(ctx, mode) }
    fun shellLendingStopped(ctx: Context): RegrasEmprestimo.Parado = host?.shellLendingStopped(ctx) ?: RegrasEmprestimo.Parado.DESLIGADO
    /** Emprestar o Device Owner (Dhizuku embutido): ligado, ligar ou desligar e por que está parado. */
    fun ownerLendingOn(ctx: Context): Boolean = host?.ownerLendingOn(ctx) ?: false
    fun setOwnerLending(ctx: Context, on: Boolean) { host?.setOwnerLending(ctx, on) }
    fun ownerLendingStopped(ctx: Context): RegrasDono.Parado = host?.ownerLendingStopped(ctx) ?: RegrasDono.Parado.DESLIGADO
    /** A HOME parada vai escurecendo (true, o padrão) ou abre o descanso de tela de antes (HomeDimmer.on e set). */
    fun homeDims(ctx: Context): Boolean = host?.homeDims(ctx) ?: true
    fun setHomeDims(ctx: Context, dim: Boolean) { host?.setHomeDims(ctx, dim) }
}
