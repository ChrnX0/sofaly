package br.paulo.tvlauncher.observer

import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import br.paulo.tvlauncher.Rotinas

/**
 * O freio "não cortar quem assiste" ([ObserverCore.blockedBy]) com os dados reais da TV (revisão global 30/11/2026,
 * item 2: o freio existia e só o teste o chamava). Ações que interrompem (reiniciar o launcher, a TV ou o app da
 * frente) passam por aqui: som tocando, controle mexido há menos de 30 min com a tela acesa ou a mesma ação há menos
 * de 6 h seguram a ação. Degrau máximo = [ObserverCore.Level.FULL] (o de fábrica; não há ajuste para baixar ainda).
 */
object SofyBrakeTv {
    /** null = pode; senão o motivo. [lastSameAt] = hora (relógio de parede) em que a mesma ação rodou (0 = nunca). */
    fun blocked(app: Context, needed: ObserverCore.Level, lastSameAt: Long): String? {
        val sound = runCatching { app.getSystemService(AudioManager::class.java)?.isMusicActive == true }.getOrDefault(true)
        val screen = runCatching { app.getSystemService(PowerManager::class.java)?.isInteractive == true }.getOrDefault(true)
        val c = context(System.currentTimeMillis(), SystemClock.elapsedRealtime(), Rotinas.teclaEm(), screen, sound, lastSameAt)
        return ObserverCore.blockedBy(needed, ObserverCore.Level.FULL, c)
    }

    /**
     * Monta o contexto do freio. A tecla vem em relógio desde o boot ([keyElapsed], 0 = nenhuma vista neste processo) e
     * vira relógio de parede. Sem tecla vista (o processo acabou de subir) conta como "mexeu agora": melhor esperar do
     * que cortar o filme de alguém logo depois de um reinício do launcher (mesma escolha de [Rotinas.minutosSemTecla]).
     */
    fun context(now: Long, elapsedNow: Long, keyElapsed: Long, screenOn: Boolean, sound: Boolean, lastSameAt: Long) =
        ObserverCore.Context(
            now = now, screenOn = screenOn, soundPlaying = sound,
            lastKeyAt = if (keyElapsed <= 0L) now else now - (elapsedNow - keyElapsed).coerceAtLeast(0L),
            lastSameActionAt = lastSameAt,
        )
}
