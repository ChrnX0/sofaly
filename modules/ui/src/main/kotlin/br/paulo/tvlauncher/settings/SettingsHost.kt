package br.paulo.tvlauncher.settings

import android.content.Context
import br.paulo.tvlauncher.privilege.RegrasDono
import br.paulo.tvlauncher.privilege.RegrasEmprestimo

/**
 * O que as Configurações pedem ao que mora no :app (refatoração G, fase C, 02/12/2026): o servidor do painel web
 * (PainelWeb), o shell e o Device Owner emprestados (ShizukuEmbutido e DonoEmprestado, presos às bibliotecas do Shizuku
 * e do Dhizuku), o pareamento pela TV (PareamentoNaTv), o jeito da HOME parada (HomeDimmer), o resumo do backup noturno
 * e os apps que faltam do "Trazer de outra TV". Ligado no CoreHooks; sem ligar (testes JVM), responde como uma TV com
 * tudo isso desligado.
 */
object SettingsHost {
    interface Host {
        fun panelOn(): Boolean
        fun applyPanel(ctx: Context)
        fun restartPanel(ctx: Context)
        fun panelPinChanged(ctx: Context)
        fun networkDriveChanged(ctx: Context)
        fun networkDriveAddress(ctx: Context): String?
        fun shellLendingMode(ctx: Context): RegrasEmprestimo.Modo
        fun setShellLendingMode(ctx: Context, mode: RegrasEmprestimo.Modo)
        fun shellLendingStopped(ctx: Context): RegrasEmprestimo.Parado
        fun ownerLendingOn(ctx: Context): Boolean
        fun setOwnerLending(ctx: Context, on: Boolean)
        fun ownerLendingStopped(ctx: Context): RegrasDono.Parado
        fun startPairing(ctx: Context): Boolean
        fun homeDims(ctx: Context): Boolean
        fun setHomeDims(ctx: Context, dim: Boolean)
        fun nightlyBackupSummary(ctx: Context): String
        fun appsMissingFromMove(ctx: Context): Int
    }

    @Volatile var host: Host? = null

    /** O servidor do painel está no ar? */
    fun panelOn(): Boolean = host?.panelOn() ?: false
    /** Liga ou desliga o painel conforme as preferências (PainelWeb.ajustar). */
    fun applyPanel(ctx: Context) { host?.applyPanel(ctx) }
    /** Painel religado: derruba as sessões e zera os erros (PainelWeb.recomecar). */
    fun restartPanel(ctx: Context) { host?.restartPanel(ctx) }
    /** PIN trocado na TV: recomeça o painel e tira o acesso dos celulares pareados (PainelWeb.pinTrocado). */
    fun panelPinChanged(ctx: Context) { host?.panelPinChanged(ctx) }
    /** A chave "Unidade de rede" mudou: liga ou desliga o anúncio na rede (PainelWeb.unidadeRedeMudou). */
    fun networkDriveChanged(ctx: Context) { host?.networkDriveChanged(ctx) }
    /** O endereço https da unidade de rede, ou null com o https fechado (PainelWeb.enderecoUnidade). */
    fun networkDriveAddress(ctx: Context): String? = host?.networkDriveAddress(ctx)
    /** Emprestar o shell (Shizuku embutido): o modo, mudar o modo e por que está parado. */
    fun shellLendingMode(ctx: Context): RegrasEmprestimo.Modo = host?.shellLendingMode(ctx) ?: RegrasEmprestimo.Modo.DESLIGADO
    fun setShellLendingMode(ctx: Context, mode: RegrasEmprestimo.Modo) { host?.setShellLendingMode(ctx, mode) }
    fun shellLendingStopped(ctx: Context): RegrasEmprestimo.Parado = host?.shellLendingStopped(ctx) ?: RegrasEmprestimo.Parado.DESLIGADO
    /** Emprestar o Device Owner (Dhizuku embutido): ligado, ligar ou desligar e por que está parado. */
    fun ownerLendingOn(ctx: Context): Boolean = host?.ownerLendingOn(ctx) ?: false
    fun setOwnerLending(ctx: Context, on: Boolean) { host?.setOwnerLending(ctx, on) }
    fun ownerLendingStopped(ctx: Context): RegrasDono.Parado = host?.ownerLendingStopped(ctx) ?: RegrasDono.Parado.DESLIGADO
    /** Começa o pareamento da depuração sem fio pela própria TV; false = sem acessibilidade (PareamentoNaTv.comecar). */
    fun startPairing(ctx: Context): Boolean = host?.startPairing(ctx) ?: false
    /** A HOME parada vai escurecendo (true, o padrão) ou abre o descanso de tela de antes (HomeDimmer.on e set). */
    fun homeDims(ctx: Context): Boolean = host?.homeDims(ctx) ?: true
    fun setHomeDims(ctx: Context, dim: Boolean) { host?.setHomeDims(ctx, dim) }
    /** A linha do backup noturno nas Configurações (BackupNoturno.resumo). */
    fun nightlyBackupSummary(ctx: Context): String = host?.nightlyBackupSummary(ctx) ?: ""
    /** Apps da outra TV que ainda faltam instalar (MudarDeTv.faltam). */
    fun appsMissingFromMove(ctx: Context): Int = host?.appsMissingFromMove(ctx) ?: 0
}
