package br.paulo.tvlauncher.alarm

import br.paulo.tvlauncher.safeSummary
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.util.Log
import br.paulo.tvlauncher.resources.R
import br.paulo.tvlauncher.txt

/**
 * Os sons do despertador: 3 arquivos WAV dentro do app (assets/alarmes/), gerados por nós.
 * Não dependem de toques do sistema (esta TV não tem nenhum).
 *
 * Toca como USAGE_MEDIA de propósito: no `dumpsys audio` desta TV o stream de ALARME sai pelo "speaker" (volume 1 de 7,
 * sem alto-falante nenhum), enquanto a MÍDIA sai pelo HDMI (volume 7). Por isso o bipe antigo saía mudo.
 */
object SomAlarme {
    /**
     * O 4º "som" (ideia 30, 14/11/2026): acordar com o último canal da TV ao vivo (uma rádio da lista também serve). A tela
     * do alarme toca só o áudio do canal, com a mesma rampa; se o canal não abrir em 20 s, cai no som suave.
     */
    const val CANAL = 3
    /** Acordar com a rádio ou o podcast (21/11/2026, [AcordarOuvindo]); a mesma tela, rampa e plano B do canal. */
    const val RADIO = 4
    const val PODCAST = 5
    val NOMES: List<String> get() = listOf(txt(R.string.som_suave), txt(R.string.som_classico), txt(R.string.som_sino), txt(R.string.som_canal),
        txt(R.string.som_radio), txt(R.string.som_podcast))
    /** Sons que tocam um endereço (canal, rádio, podcast), não um arquivo do app. */
    fun deFora(som: Int) = som >= CANAL
    private val ARQUIVOS = listOf("alarmes/suave.wav", "alarmes/classico.wav", "alarmes/sino.wav")

    /**
     * Rampa de volume: segundos para ir do mínimo ao máximo. Desde o #304 o som SEMPRE sobe em pelo menos
     * [RAMPA_MIN_SEG] (Paulo: acordar devagar), então "Direto" e "1 min" eram opções que mentiam
     * (debug 20/11/2026): ficam só as que acontecem de verdade. Alarmes antigos com 0 ou 60 contam como a primeira.
     */
    /** A subida mínima do som do alarme, em segundos (a tela que toca, AlarmeTocandoActivity, também usa). */
    const val RAMPA_MIN_SEG = 90
    val RAMPAS = listOf(RAMPA_MIN_SEG, 120)
    fun rampaReal(seg: Int) = RAMPAS.lastOrNull { it <= seg } ?: RAMPAS.first()
    fun rampaTexto(seg: Int) = if (rampaReal(seg) <= RAMPA_MIN_SEG) txt(R.string.som_rampa1) else txt(R.string.som_rampa2)

    /**
     * Cria o player em loop, sem segurar a thread de quem chama (caça 03/12/2026): o prepare() síncrono de antes esperava o mediaserver abrir
     * o arquivo na thread da tela, quando o alarme abria e a cada prévia. [pronto] recebe o player preparado, ainda não
     * iniciado, ou null se falhou (aí este player já está solto); vem na thread de quem chamou (precisa de Looper).
     * [CANAL] = o suave (prévia e plano B). Devolve o player em preparo, para soltar (release) se a tela fechar antes; solto antes de ficar pronto, [pronto]
     * não vem.
     */
    fun criarSemEsperar(ctx: Context, som: Int, pronto: (MediaPlayer?) -> Unit): MediaPlayer? {
        var avisou = false
        fun avisar(mp: MediaPlayer?) { if (!avisou) { avisou = true; pronto(mp) } }
        var mp: MediaPlayer? = null
        return try {
            val afd = ctx.assets.openFd(ARQUIVOS[if (deFora(som)) 0 else som.coerceIn(0, ARQUIVOS.size - 1)])
            MediaPlayer().also { m ->
                mp = m
                m.setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                m.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                m.isLooping = true
                m.setOnPreparedListener { avisar(it) }
                m.setOnErrorListener { p, o, extra ->
                    Log.w("TvLauncher.Alarme", "som $som falhou: erro $o/$extra")
                    // Já entregue (tocando): não solta. A tela segue com ele (rampa: setVolume num player solto lança
                    // IllegalStateException e derrubava o alarme, ex.: mediaserver reiniciou); fica como era antes.
                    if (avisou) return@setOnErrorListener false
                    p.release(); avisar(null); true
                }
                m.prepareAsync()
            }
        } catch (e: Exception) {
            Log.w("TvLauncher.Alarme", "som $som falhou: ${e.safeSummary()}")
            runCatching { mp?.release() }
            avisar(null)
            null
        }
    }
}
