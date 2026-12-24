package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.TvAccessibility
import android.graphics.Color
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.ScreenFilm
import br.paulo.tvlauncher.network.VolumeLg
import br.paulo.tvlauncher.settings.Extras

/**
 * Desligar suave (12/11/2026, ideia 5): nos últimos [DURACAO_MS] do timer de sono ("desligar em 30 min"), a tela escurece
 * aos poucos e o volume desce até [QUEDA_VOLUME] do que era, em vez de cortar de uma vez. Quem dormiu não acorda com o
 * silêncio súbito; quem está acordado percebe e cancela.
 *
 * A película é a mesma janela do filtro noturno (TYPE_ACCESSIBILITY_OVERLAY, sem foco). Não apaga a imagem, então não
 * esbarra no HDMI-CEC. O volume volta ao de antes alguns segundos depois de a tela apagar (na próxima vez que a TV ligar,
 * o som está normal) ou se o timer for cancelado.
 *
 * LG pareada ([VolumeLg], ideia 49): onde o volume do Android é fixo (HDMI), quem desce é o volume da própria LG, pela rede.
 *
 * Chave: [Extras.Chave.SONO_SUAVE] (ligada por padrão: só age quando alguém marcou o timer).
 */
object SonoSuave {
    private const val TAG = "TvLauncher.SonoSuave"
    const val DURACAO_MS = 5 * 60_000L
    const val QUEDA_VOLUME = 0.3          // termina em 30% do volume de antes
    const val ESCURO_MAX = 0.65           // película termina 65% opaca
    private const val PASSO_MS = 10_000L

    /** Regra pura: quanto do caminho já andou (0..1) entre [inicio] e [fim]. */
    fun fracao(agora: Long, inicio: Long, fim: Long): Double =
        if (fim <= inicio) 1.0 else ((agora - inicio).toDouble() / (fim - inicio)).coerceIn(0.0, 1.0)

    /** Regra pura: volume no ponto [f] (0..1), descendo em linha reta de [original] até [QUEDA_VOLUME] dele. Nunca 0 se era > 0. */
    fun volume(original: Int, f: Double): Int {
        if (original <= 0) return original
        val alvo = original * (1 - (1 - QUEDA_VOLUME) * f.coerceIn(0.0, 1.0))
        return Math.round(alvo).toInt().coerceIn(1, original)
    }

    /** Regra pura: opacidade da película (0..255) no ponto [f]. */
    fun alfa(f: Double): Int = (ESCURO_MAX * f.coerceIn(0.0, 1.0) * 255).toInt()

    private val ui by lazy { Handler(Looper.getMainLooper()) }
    private val pelicula = ScreenFilm()
    private var volumeAntes = -1
    @Volatile private var lgAntes = -1   // volume da LG quando começou (-1 = sem LG ou ainda não leu)

    /**
     * Para quem vai desligar a LG (Desligamento): pega o volume dela de antes e tira daqui, assim o [parar] não tenta
     * devolver o volume a uma LG já desligada. -1 = nada a devolver.
     */
    fun tomarLgAntes(): Int { val v = lgAntes; lgAntes = -1; return v }
    /** O volume que a LG está recebendo de volta agora (pela rede, demora): quem recomeça a descida parte dele, não do que ler no meio. */
    @Volatile private var lgVoltando = -1
    private var fim = 0L
    private var inicio = 0L

    private val passo = object : Runnable {
        override fun run() {
            val svc = TvAccessibility.service ?: return
            val f = fracao(System.currentTimeMillis(), inicio, fim)
            val am = svc.getSystemService(AudioManager::class.java)
            if (volumeAntes > 0) try {
                val alvo = volume(volumeAntes, f)
                if (am.getStreamVolume(AudioManager.STREAM_MUSIC) > alvo) am.setStreamVolume(AudioManager.STREAM_MUSIC, alvo, 0)
            } catch (_: Exception) {} // limpeza do fim do sono suave; o volume é refeito na próxima sessão
            val lg = lgAntes
            if (lg > 0) { val app = svc.applicationContext; Fundo.rodar("SonoSuave-lg") { VolumeLg.baixarAte(app, volume(lg, f)) } }
            pelicula.put(svc, Color.argb(alfa(f), 0, 0, 0))
            if (f < 1.0) ui.postDelayed(this, PASSO_MS)
        }
    }

    /** Começa a descida, terminando em [fimMs] (a hora de desligar). Pode chamar de qualquer thread. */
    fun comecar(ctx: android.content.Context, fimMs: Long) {
        val app = ctx.applicationContext
        if (!Extras.ligado(app, Extras.Chave.SONO_SUAVE)) return
        ui.post {
            if (!TvAccessibility.on) return@post
            if (volumeAntes < 0) volumeAntes = try {
                app.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC)
            } catch (_: Exception) { -1 }
            if (lgAntes < 0) lgAntes = lgVoltando
            if (lgAntes < 0 && VolumeLg.configurado(app)) Fundo.rodar("SonoSuave-lg") {
                VolumeLg.nivel(app)?.let { if (lgAntes < 0) lgAntes = it.nivel }
            }
            fim = fimMs; inicio = System.currentTimeMillis()
            Log.i(TAG, "descendo até ${fimMs - inicio} ms (volume era $volumeAntes)")
            ui.removeCallbacks(passo); ui.post(passo)
        }
    }

    /**
     * Para e devolve tudo como era. [esperarMs] > 0 = devolve o volume só depois (a tela acabou de apagar: subir o volume
     * agora daria um susto antes de o CEC desligar a TV).
     */
    fun parar(ctx: android.content.Context, esperarMs: Long = 0L) {
        val app = ctx.applicationContext
        ui.post {
            ui.removeCallbacks(passo)
            pelicula.remove()
            val v = volumeAntes
            volumeAntes = -1
            val lg = lgAntes
            lgAntes = -1
            if (lg > 0) {
                lgVoltando = lg
                depois(esperarMs) { Fundo.rodar("SonoSuave-lg") { try { VolumeLg.irPara(app, lg) } finally { lgVoltando = -1 } } }
            }
            if (v > 0) depois(esperarMs) {
                try { app.getSystemService(AudioManager::class.java).setStreamVolume(AudioManager.STREAM_MUSIC, v, 0) } catch (_: Exception) {} // o passo de volume é um entre muitos; o próximo passo corrige
            }
        }
    }

    /**
     * Sem espera, roda NA HORA (já estamos na thread da tela). Pela fila, a devolução do volume caía depois do [comecar]
     * que vem logo atrás (trocar "desligar em 5 min" por "em 3 min"): ele lia o volume já baixo como se fosse o de antes,
     * e a TV ficava com ele baixo.
     */
    private fun depois(ms: Long, acao: () -> Unit) { if (ms <= 0) acao() else ui.postDelayed(acao, ms) }
}
