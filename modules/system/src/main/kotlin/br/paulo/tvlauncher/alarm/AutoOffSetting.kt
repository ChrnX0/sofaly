package br.paulo.tvlauncher.alarm

import android.content.Context
import br.paulo.tvlauncher.Prefs

/**
 * O ajuste "Desligar sozinha" (refatoração G, 02/12/2026: era a parte de ajuste do AutoDesligar, que mora no :ui por
 * desenhar o aviso na tela). Desceu para os hábitos da Sofy, no :system, lerem sem depender da tela. Mesma chave, mesmas
 * opções e mesmo padrão de antes: nada muda na TV. Quem grava continua sendo o AutoDesligar.definir.
 */
object AutoOffSetting {
    /** Minutos sem tecla nas preferências "launcher"; 0 = desligado. */
    const val KEY = "auto_desligar_min"
    /** Opções oferecidas na TV e no painel. 0 = nunca. */
    val OPTIONS = listOf(0, 30, 60, 90, 120, 180, 240)
    /**
     * Sem escolha gravada: 1 h sem tecla E sem som (11/12/2026; era 180). Com som tocando a TV segue ligada até o teto
     * de 3 h sem tecla (AutoDesligarRegra.TETO_MIDIA_MIN), então o filme e a TV ao vivo não mudam: só a TV parada na
     * home, ou num filme pausado, apaga antes, em vez de ficar 3 h acesa para ninguém (vieses fase 1, item 21).
     * Quem escolheu um tempo, inclusive 3 h ou "Nunca", tem a chave gravada e continua igual.
     */
    const val DEFAULT_MIN = 60

    fun minutes(ctx: Context): Int = ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).getInt(KEY, DEFAULT_MIN)
}
