package br.paulo.tvlauncher.listen

import br.paulo.tvlauncher.safeSummary
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import android.util.Log

/**
 * Toca o ruído para dormir ([SleepNoise], 01/12/2026) num [AudioTrack] próprio: 44,1 kHz, mono, float, gerado aqui
 * (sem rede, sem arquivo). Mora dentro do OuvirServico (:player), que cuida do primeiro plano, da sessão de mídia, do
 * foco de áudio e do estado para a HOME.
 *
 * Thread própria (exceção do CLAUDE.md ao Fundo.rodar: é um laço sem fim enquanto toca). A cada ~100 ms gera um bloco e
 * aplica o ganho de [SleepNoise.ganho] amostra a amostra (rampa linear entre blocos, sem degrau audível). Quando o fim
 * devagar chega ao zero, chama [aoAcabar] (da thread do som; quem recebe passa para a thread da tela).
 *
 * [fimEm] e o começo são do relógio do aparelho (elapsedRealtime): pausar não estica o timer, como no da rádio.
 */
class SleepNoisePlayer(val cor: SleepNoise.Cor, fimEm: Long, private val aoAcabar: () -> Unit) {
    private companion object {
        const val TAG = "TvLauncher.Ruido"
        const val BLOCO = SleepNoise.TAXA / 10   // 100 ms
    }

    private val inicio = SystemClock.elapsedRealtime()
    /** Quando o som acaba (elapsedRealtime); 0 = sem timer. Muda pelo menu Som (timer novo). */
    @Volatile var fimEm: Long = fimEm
    @Volatile var pausado = false
        private set
    @Volatile private var vivo = true
    private var faixa: AudioTrack? = null
    private var linha: Thread? = null

    /** Som saindo agora (começou e não está pausado). */
    val tocando: Boolean get() = vivo && !pausado && faixa != null

    fun comecar(): Boolean {
        val f = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SleepNoise.TAXA).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                // 4 blocos (400 ms) e nunca abaixo do mínimo do aparelho: a thread pode atrasar num Chromecast de 32 bits.
                .setBufferSizeInBytes(maxOf(BLOCO * 4 * 4, AudioTrack.getMinBufferSize(SleepNoise.TAXA,
                    AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrElse { Log.w(TAG, "sem AudioTrack: ${it.safeSummary()}"); return false }
        faixa = f
        linha = Thread({ laco(f) }, "RuidoDormir").apply { isDaemon = true; start() }
        return true
    }

    private fun laco(f: AudioTrack) {
        runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO) }   // sem engasgo
        val gen = SleepNoise.Gerador(cor, (System.nanoTime() xor 0x5DEECE66DL).toInt())
        val buf = FloatArray(BLOCO)
        var ganhoAntes = 0f
        var tocandoFaixa = false
        try {
            while (vivo) {
                if (pausado) {
                    if (tocandoFaixa) { runCatching { f.pause() }; tocandoFaixa = false }
                    // O timer corre pausado também (relógio do aparelho): chegou ao fim pausado = acabou, não fica esperando.
                    val fimP = fimEm
                    if (SleepNoise.acabou(SystemClock.elapsedRealtime() - inicio, if (fimP > 0) fimP - inicio else 0L)) { vivo = false; aoAcabar(); break }
                    Thread.sleep(50); continue
                }
                if (!tocandoFaixa) { f.play(); tocandoFaixa = true }
                val agora = SystemClock.elapsedRealtime()
                val fim = fimEm
                val total = if (fim > 0) fim - inicio else 0L
                val decorrido = agora - inicio
                if (SleepNoise.acabou(decorrido, total)) { vivo = false; aoAcabar(); break }
                // Nunca sobe mais rápido que a subida do começo (timer trocado no meio do fim devagar: sem pulo).
                val ganho = SleepNoise.suavizar(ganhoAntes, SleepNoise.ganho(decorrido, total), BLOCO * 1000L / SleepNoise.TAXA)
                gen.encher(buf)
                val passo = (ganho - ganhoAntes) / buf.size
                for (i in buf.indices) buf[i] *= ganhoAntes + passo * i
                ganhoAntes = ganho
                // Negativo = o som do Android caiu (ERROR_DEAD_OBJECT) e o write volta na hora: ignorado, o laço girava mudo sem
                // parar até o timer (24/12/2026). Vira o mesmo fim dos outros erros: a tela deixa de dizer que está tocando.
                val escrito = f.write(buf, 0, buf.size, AudioTrack.WRITE_BLOCKING)
                if (escrito < 0) throw java.io.IOException("AudioTrack parou ($escrito)")
            }
        } catch (e: InterruptedException) {
            // soltar() durante a pausa: só sai.
        } catch (e: Exception) {
            Log.w(TAG, "ruído parou: ${e.safeSummary()}")
            if (vivo) { vivo = false; aoAcabar() }
        } finally {
            runCatching { f.pause(); f.flush() }
            runCatching { f.release() }
        }
    }

    fun pausar() { pausado = true }
    fun continuar() { pausado = false }

    /** Para e solta o som (a thread solta o AudioTrack ao sair). Pode chamar mais de uma vez. */
    fun soltar() {
        if (!vivo && linha == null) return
        vivo = false
        linha?.interrupt(); linha = null
        faixa = null
    }
}
