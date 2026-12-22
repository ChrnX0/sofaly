package br.paulo.tvlauncher

import android.os.SystemClock

/**
 * Há quanto tempo ninguém mexe na TV (tecla do controle, do painel ou do MCP). Refatoração G, 01/12/2026: a hora mora
 * aqui, no :core, para o reparo do Wi-Fi (HistoricoRede, no :system) e o véu da tela inicial lerem sem depender do
 * AutoDesligar (no :ui, que desenha o aviso de "vai desligar"). Quem grava continua sendo o AutoDesligar.
 */
object TvIdle {
    /** elapsedRealtime da última tecla. Começa "agora": o processo acabou de subir (a TV ligou ou o launcher reiniciou). */
    @Volatile var lastKeyAt: Long = SystemClock.elapsedRealtime()

    /**
     * Alguém já mexeu desde que este processo subiu? Só gente (controle, painel, MCP): a tela acender zera a hora acima,
     * mas não conta aqui. Lido na volta de um reinício automático (ReturnToSleep).
     */
    @Volatile var used = false

    /** Milissegundos desde a última tecla. */
    fun ms(): Long = SystemClock.elapsedRealtime() - lastKeyAt
}
