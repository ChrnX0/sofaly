package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import br.paulo.tvlauncher.backup.BackupNoturno

/** Recebe o alarme do backup noturno (não exportado: só o PendingIntent do próprio launcher chega aqui). */
class BackupNoturnoReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        // O trabalho (PBKDF2 + gravar + SMB com até 45 s de espera, e talvez um "Fazer agora" na fila) pode passar do
        // limite de ~60 s de um broadcast com goAsync, e aí o Android mataria o processo (a HOME). Então: wake lock
        // parcial com teto de 10 min (a CPU fica acordada até o fim) e o broadcast termina já.
        val wl = ctx.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tvlauncher:backupNoturno")
            ?.apply { setReferenceCounted(false); acquire(10 * 60_000L) }
        BackupNoturno.peloAlarme(ctx, intent.getIntExtra(BackupNoturno.EXTRA_TENTATIVA, 0)) {
            runCatching { if (wl?.isHeld == true) wl.release() }
        }
    }
}
