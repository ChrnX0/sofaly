package br.paulo.tvlauncher

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import br.paulo.tvlauncher.resources.R

/**
 * Mantém vivo o processo `:player` enquanto ele transmite para outra TV.
 * Porquê: a sessão do Cast (conexão, batimento, parar) mora no `:player`; sem tela nem serviço em primeiro plano o Android
 * o congela em poucos segundos (visto na Sala em 03/12/2026: "freezing tv.sofaly.launcher:player", o receptor derrubou a
 * conexão por silêncio e o "parar" do painel não chegava).
 * Para quê: transmitir continuar firme e dar para parar depois, mesmo com a TV de origem na home.
 * Como: serviço em primeiro plano (tipo mediaPlayback, como o do rádio) com uma notificação discreta, ligado por [segurar] quando
 * a transmissão começa e solto por [soltar] quando acaba. Só no `:player` (no principal nada congela, e subir o `:player` à toa gasta memória).
 * Liga com: [br.paulo.tvlauncher.network.CastToTv] (liga e solta), [OuvirServico] (mesmo canal de ideia, outro número).
 */
class CastServico : Service() {
    /** No :player, ajustes pelo dono do processo principal (CrossProcessPrefs.kt). */
    override fun attachBaseContext(base: Context) = super.attachBaseContext(CrossProcessPrefs.wrap(base))

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CANAL) == null)
            nm?.createNotificationChannel(NotificationChannel(CANAL, getString(R.string.cast_menu), NotificationManager.IMPORTANCE_LOW))
        val destino = i?.getStringExtra(EXTRA_DESTINO).orEmpty()
        val n = Notification.Builder(this, CANAL).setSmallIcon(R.drawable.ic_ouvir).setOngoing(true)
            .setContentTitle(getString(R.string.cast_menu))
            .apply { if (destino.isNotEmpty()) setContentText(getString(R.string.cast_tocando, destino)) }
            .build()
        try {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } catch (e: Exception) {
            Log.w(TAG, "primeiro plano: ${e.safeSummary()}")
            stopSelf()   // sem primeiro plano o Android derruba o processo por não chamar startForeground a tempo
        }
        return START_NOT_STICKY
    }

    companion object {
        private const val TAG = "TvLauncher.Cast"
        private const val CANAL = "cast"
        private const val NOTIF_ID = 8708
        private const val EXTRA_DESTINO = "destino"

        fun noPlayer(): Boolean = Build.VERSION.SDK_INT >= 28 && android.app.Application.getProcessName().endsWith(":player")

        /** Liga ao começar a transmitir. Fora do `:player` não faz nada. Nunca lança: sem isso a transmissão só fica sujeita ao congelamento. */
        fun segurar(ctx: Context, destino: String) {
            if (!noPlayer()) return
            runCatching { ctx.startForegroundService(Intent(ctx, CastServico::class.java).putExtra(EXTRA_DESTINO, destino)) }
                .onFailure { Log.w(TAG, "segurar: ${it.safeSummary()}") }
        }

        fun soltar(ctx: Context) {
            if (!noPlayer()) return
            runCatching { ctx.stopService(Intent(ctx, CastServico::class.java)) }
        }
    }
}
