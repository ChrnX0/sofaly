package br.paulo.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import br.paulo.tvlauncher.panel.PainelApps

/** Recebe o resultado do PackageInstaller (desinstalar e instalar, ver PainelApps). Não exportado: só o nosso PendingIntent chega. */
class ResultadoDesinstalarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != PainelApps.ACAO_RESULTADO) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val mensagem = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.i("TvLauncher.PainelApps", "resultado desinstalar id=${intent.getIntExtra("id", -1)} status=$status $mensagem")
        PainelApps.resultado(intent.getIntExtra("id", -1), status, mensagem)
    }
}
