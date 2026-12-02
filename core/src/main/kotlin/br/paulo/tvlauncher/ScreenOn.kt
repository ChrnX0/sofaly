package br.paulo.tvlauncher

import android.os.SystemClock

/**
 * Quando a tela acendeu pela última vez (elapsedRealtime); Long.MAX_VALUE = apagada. O SaudeAcesso (no :app) grava ao
 * receber SCREEN_ON/OFF; a saúde do shell e do túnel e a HOME (Home.janelaApareceu -> HomeAoAcordar) leem.
 * Revisão 10/11/2026: o relógio desde o boot conta o sono, então uma queda vista às 23h virava "fora há 8 h" ao ligar a
 * TV de manhã; o tempo fora só conta a partir daqui. Começa em "agora" (processo novo com a tela acesa).
 * Saiu do SaudeAcesso na Refatoração G (02/12/2026) para a HOME ler sem depender do :app.
 */
object ScreenOn {
    @Volatile var since: Long = SystemClock.elapsedRealtime()
}
