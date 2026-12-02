package br.paulo.tvlauncher.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import br.paulo.tvlauncher.Desligamento
import br.paulo.tvlauncher.Fundo

/**
 * Toca um som para dormir ([SleepNoise]) por N minutos e, no fim, a TV desliga pelo timer de sono que já existe.
 *
 * Porquê: dormir com a TV em silêncio ou com programa ligado; o Sofaly tinha o timer, mas nada para tocar.
 * Para quê: "chuva por 30 minutos" e pronto; o volume desce nos últimos segundos e a TV apaga.
 * Como: gera o trecho em segundo plano, repete num AudioTrack estático em laço, agenda o [Desligamento] para a mesma hora e
 * para o som sozinho (com descida de volume). Um som por vez: pedir outro troca o atual. Fica no processo do launcher.
 */
object SleepSoundTv {
    private val principal = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var tipo: SleepNoise.Kind? = null
    private var fimEm = 0L
    private var geracao = 0   // cada início/parada muda; um timer velho que acorda vê que não é mais o seu e não faz nada

    /** "tocando chuva, faltam 25 min" ou "parado": o que o adb e o painel mostram. */
    fun estado(): String = tipo?.let { "tocando ${it.name.lowercase()}, faltam ${maxOf(0L, (fimEm - System.currentTimeMillis()) / 60_000L)} min" } ?: "parado"

    fun iniciar(ctx: Context, kind: SleepNoise.Kind, minutos: Int, desligarTv: Boolean = true) {
        require(minutos in 1..480) { "minutos fora de 1..480" }
        val app = ctx.applicationContext
        val minha = synchronized(this) { ++geracao }
        parar(app, mexerNaGeracao = false)
        Fundo.rodar("ruido-gerar") {
            val amostras = SleepNoise.loop(kind)
            principal.post {
                if (minha != geracao) return@post   // alguém pediu outra coisa enquanto o trecho era gerado
                tocar(amostras)
                tipo = kind; fimEm = System.currentTimeMillis() + minutos * 60_000L
                if (desligarTv) Desligamento.agendar(app, minutos)
                agendarFim(app, minha, minutos)
            }
        }
    }

    fun parar(ctx: Context, mexerNaGeracao: Boolean = true) {
        if (mexerNaGeracao) synchronized(this) { geracao++ }
        principal.removeCallbacksAndMessages(null)
        track?.let { runCatching { it.stop() }; runCatching { it.release() } }
        track = null; tipo = null; fimEm = 0L
    }

    private fun tocar(amostras: ShortArray) {
        val t = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(SleepNoise.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(amostras.size * 2)
            .build()
        t.write(amostras, 0, amostras.size)
        t.setLoopPoints(0, amostras.size, -1)
        t.play()
        track = t
    }

    /** Nos últimos [FADE_S] segundos o volume do som desce em degraus até zero; depois para. */
    private const val FADE_S = 20

    private fun agendarFim(ctx: Context, minha: Int, minutos: Int) {
        val total = minutos * 60
        val degraus = minOf(FADE_S, total)
        for (d in 0..degraus) {
            val quando = (total - degraus + d) * 1000L
            principal.postDelayed({
                if (minha != geracao) return@postDelayed
                val vol = SleepNoise.fadeVolume(d, degraus)
                track?.setVolume(vol)
                if (d >= degraus) parar(ctx)
            }, quando)
        }
    }
}
