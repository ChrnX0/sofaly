package br.paulo.tvlauncher.network

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import br.paulo.tvlauncher.Prefs

/**
 * Fone Bluetooth (ou com fio) caiu = o que está tocando pausa (regra e porquês em [HeadphonesRules], no :core).
 * Vale para qualquer app com sessão de mídia, não só o nosso player. Ligado uma vez, no processo principal (LauncherApp).
 */
object HeadphonesGuard {
    private const val TAG = "TvLauncher.Fone"
    @Volatile private var started = false

    fun start(ctx: Context) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
                val am = app.getSystemService(AudioManager::class.java) ?: return
                val enabled = app.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE)
                    .getBoolean(HeadphonesRules.PREF, true)
                if (!HeadphonesRules.shouldPause(enabled, am.isMusicActive)) return
                // A tecla "pausar" vai para a sessão de mídia ativa (YouTube, Netflix, o nosso player...).
                val t = SystemClock.uptimeMillis()
                am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
                am.dispatchMediaKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE, 0))
                Log.i(TAG, "saída de som saiu do fone: pausei o que tocava")
            }
        }
        val filtro = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        // Aviso do sistema: chega mesmo com o receiver não exportado.
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filtro, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(receiver, filtro)
    }
}
