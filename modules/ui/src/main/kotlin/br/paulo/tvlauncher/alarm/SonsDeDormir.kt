package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import br.paulo.tvlauncher.settings.Extras

/**
 * Sons para dormir (03/12/2026, pedido nº 1 do LetiHome Plus e do Monet: "chuva", "ruído branco").
 *
 * Porquê: quem dorme com a TV ligada quer um som contínuo e sem anúncio, não um vídeo. Para quê: o timer de sono
 * ("desligar em 30 min") passa a poder tocar ruído branco, rosa ou marrom até a TV desligar. Como: [NoiseGen] gera o
 * áudio no aparelho (sem arquivo, sem licença) e um AudioTrack o toca em laço. Liga e desliga junto do [Desligamento]:
 * marcou o timer -> começa; cancelou ou desligou -> para. A descida de volume dos últimos 5 min é a do [SonoSuave], que
 * mexe no volume de mídia, o mesmo deste som. Pede o foco de áudio, então o que estava tocando pausa.
 *
 * Chave: "sono_ruido" (0 desligado, padrão; 1 branco, 2 rosa, 3 marrom). Só toca com o timer de sono marcado.
 */
object SonsDeDormir {
    private const val TAG = "TvLauncher.SonsDeDormir"
    const val CHAVE = "sono_ruido"

    fun escolha(ctx: Context): Int = Extras.numero(ctx, CHAVE, 0).takeIf { it in 0..NoiseGen.Tipo.entries.size } ?: 0
    fun definir(ctx: Context, n: Int) { Extras.definirNumero(ctx, CHAVE, n.coerceIn(0, NoiseGen.Tipo.entries.size)) }

    @Volatile private var fio: Thread? = null
    @Volatile private var pedidoFoco: AudioFocusRequest? = null

    /** Começa o ruído escolhido; sem escolha (0) não faz nada. Chamar de qualquer thread. */
    @Synchronized fun comecar(ctx: Context) {
        val tipo = NoiseGen.Tipo.de(escolha(ctx)) ?: return
        parar(ctx)
        val app = ctx.applicationContext
        val am = app.getSystemService(AudioManager::class.java)
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
        pedidoFoco = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attrs).build().also { am.requestAudioFocus(it) }
        val t = Thread({ tocar(tipo, attrs) }, "sons-de-dormir").apply { isDaemon = true }
        fio = t
        t.start()
        Log.i(TAG, "ruído $tipo ligado")
    }

    @Synchronized fun parar(ctx: Context) {
        val t = fio
        fio = null
        t?.interrupt()
        pedidoFoco?.let { ctx.applicationContext.getSystemService(AudioManager::class.java).abandonAudioFocusRequest(it) }
        pedidoFoco = null
        if (t != null) Log.i(TAG, "ruído desligado")
    }

    fun tocando(): Boolean = fio?.isAlive == true

    private fun tocar(tipo: NoiseGen.Tipo, attrs: AudioAttributes) {
        val bloco = ShortArray(NoiseGen.TAXA_HZ / 4)   // 250 ms por escrita
        val minimo = AudioTrack.getMinBufferSize(NoiseGen.TAXA_HZ, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val faixa = try {
            AudioTrack.Builder().setAudioAttributes(attrs)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(NoiseGen.TAXA_HZ).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setTransferMode(AudioTrack.MODE_STREAM).setBufferSizeInBytes(maxOf(minimo, bloco.size * 4)).build()
        } catch (e: Exception) { Log.w(TAG, "sem AudioTrack: ${e.safeSummary()}"); return }
        val gerador = NoiseGen(tipo, System.nanoTime())
        try {
            faixa.play()
            while (!Thread.currentThread().isInterrupted && fio === Thread.currentThread()) {
                gerador.preencher(bloco)
                if (faixa.write(bloco, 0, bloco.size) < 0) break   // a escrita bloqueia até haver espaço: é o relógio do laço
            }
        } catch (e: Exception) { Log.w(TAG, "ruído parou: ${e.safeSummary()}") }
        finally { runCatching { faixa.stop() }; faixa.release() }
    }
}
