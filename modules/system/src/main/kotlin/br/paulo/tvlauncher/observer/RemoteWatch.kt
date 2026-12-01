package br.paulo.tvlauncher.observer

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.TvShell

/**
 * O lado Android da vigia do controle travado (regras e porquês em [RemoteWatchRules]). MODO SOMBRA: só lê e registra
 * no barramento da Sofy; não mexe no Bluetooth. Ligada uma vez, no processo principal (LauncherApp).
 */
object RemoteWatch {
    private const val TAG = "TvLauncher.RemoteWatch"
    @Volatile private var started = false
    @Volatile private var desde: Long? = null
    @Volatile private var jaRegistrado = false
    private val ui by lazy { Handler(Looper.getMainLooper()) }

    /**
     * [shellEsperado]: o shell próprio já funcionou nesta TV? Sem ele, nem tenta (não acorda a depuração sem fio de uma
     * TV que nunca pareou).
     */
    fun start(ctx: Context, shellEsperado: (Context) -> Boolean) {
        if (started) return
        started = true
        val app = ctx.applicationContext
        ui.postDelayed(object : Runnable {
            override fun run() {
                Fundo.rodar("remote-watch") { runCatching { checar(app, shellEsperado) } }
                ui.postDelayed(this, RemoteWatchRules.INTERVALO_MS)
            }
        }, RemoteWatchRules.INTERVALO_MS)
    }

    private fun checar(app: Context, shellEsperado: (Context) -> Boolean) {
        if (!shellEsperado(app)) return
        val estado = RemoteWatchRules.parse(TvShell.run(app, RemoteWatchRules.COMANDO))
        val p = RemoteWatchRules.avaliar(System.currentTimeMillis(), estado, desde, jaRegistrado)
        desde = p.desde; jaRegistrado = p.jaRegistrado
        if (!p.registrar) return
        Log.w(TAG, "controle Bluetooth talvez travado: le_connectability_state=$estado há mais de 1 h (modo sombra, nada feito)")
        SofyBusTv.emit(app, SofyBus.Source.DEVICE, "remote_stuck", ok = false, detail = "le_connectability=$estado")
    }
}
