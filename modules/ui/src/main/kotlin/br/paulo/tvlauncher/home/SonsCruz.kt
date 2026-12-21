package br.paulo.tvlauncher.home

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import br.paulo.tvlauncher.input.SomNavegacaoTv
import br.paulo.tvlauncher.settings.Extras
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Sons da tela inicial em cruz (Paulo, 18/11/2026: "uns sons conforme for trocando"). São NOSSOS: gerados aqui em código
 * (senoides com envelope), nenhum arquivo copiado de outro sistema. Curtos (40-140 ms) e baixos.
 *
 * Como funciona: cada som vira um AudioTrack estático (o PCM gerado aqui, já na memória) numa linha própria
 * ("sons-cruz"), criado no 1º toque e solto fora da HOME. Ligado de fábrica (Extras "cruz_sons"); fica mudo enquanto outro áudio toca (vídeo, rádio, podcast), para não
 * pingar por cima, e respeita o volume de "sistema" da TV.
 *
 * Por que não SoundPool (08/12/2026): o load do SoundPool passa o arquivo pelo MediaExtractor do sistema, e na Sala
 * (Android 14, 32 bits) isso abortou o processo inteiro do launcher num erro de CFI dentro da libmedia
 * (`BpMediaExtractorService::makeExtractor`, linha SoundDecoder_1, v491752, 08/12 09:08). Sem launcher, a TV cai na
 * home do Google. O AudioTrack estático toca o PCM direto, sem extrator, sem arquivo e sem linha de decodificação.
 */
object SonsCruz {
    enum class Som { ANDAR, GRUPO, ABRIR, BORDA }

    const val CHAVE = "cruz_sons"

    /**
     * A cruz está na frente (MainActivity entre onResume e onPause). Com os sons dela ligados, o clique antigo do Android
     * ([SomNavegacaoTv], Extras "Som de navegação") se cala ali, senão cada tecla tocava DOIS sons (visto na Sala, 18/11/2026).
     */
    @Volatile var naFrente = false
    fun cuidaDaTela(ctx: Context) = naFrente && ligado(ctx)
    fun ligado(ctx: Context) = Extras.numero(ctx, CHAVE, 1) != 0
    fun definir(ctx: Context, sim: Boolean) { Extras.definirNumero(ctx, CHAVE, if (sim) 1 else 0); if (!sim) soltar() }

    private const val TAXA = 44100
    private const val VOLUME = 0.32f

    /** A linha dos sons: cria, toca e solta os [faixas] (nunca na thread da tela; criar e tocar são IPC com o áudio). */
    private val maoLazy = lazy {
        Handler(HandlerThread("sons-cruz", android.os.Process.THREAD_PRIORITY_AUDIO).apply { start() }.looper)
    }
    private val mao by maoLazy
    /** Um AudioTrack estático por som. Só é mexido na linha [mao]. */
    private val faixas = HashMap<Som, AudioTrack>()

    /**
     * Toca [som]. Com [categoria], GRUPO e ABRIR saem na nota dela ([tom]): cada categoria tem a sua, e todas são da mesma
     * escala pentatônica, que soa bem em qualquer ordem (estudo da HOME, 18/11/2026). Na noite da casa ([volume]) sai mais baixo.
     */
    fun tocar(ctx: Context, som: Som, categoria: CruzLogica.Categoria? = null) {
        if (!ligado(ctx)) return
        val app = ctx.applicationContext
        val v = volumeAgora(app)
        val t = tom(som, categoria)
        mao.post { tocarAqui(app, som, v, t) }
    }

    /**
     * Toca [som] mesmo com os sons da cruz desligados: é aviso, não enfeite. Hoje só o leitor de foco usa ([VozFoco]):
     * no boot a voz do Google demora ~35 s para a 1ª fala (Sala, 09/12/2026), e quem não enxerga ficava esse tempo sem
     * saber se a TV tinha ligado.
     */
    fun avisar(ctx: Context, som: Som) {
        val app = ctx.applicationContext
        val v = volumeAgora(app)
        mao.post { tocarAqui(app, som, v, 1f, aviso = true) }
    }

    /** Na linha [mao]: mudo se outro áudio toca; senão recomeça a faixa do som do início, no tom e volume pedidos. */
    private fun tocarAqui(app: Context, som: Som, volume: Float, tom: Float, aviso: Boolean = false) {
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am?.isMusicActive == true || (!aviso && !ligado(app))) return
        val f = faixas[som] ?: criar(som)?.also { faixas[som] = it } ?: return
        try {
            if (f.playState != AudioTrack.PLAYSTATE_STOPPED) f.stop()
            f.reloadStaticData()
            f.playbackRate = (TAXA * tom).toInt()
            f.setVolume(volume)
            f.play()
        } catch (_: Exception) {
            // faixa morta (o servidor de áudio reiniciou, por exemplo): solta; o próximo toque cria outra
            faixas.remove(som)
            runCatching { f.release() }
        }
    }

    /** O AudioTrack estático de [som], já com o PCM dentro; null se o sistema recusar. */
    private fun criar(som: Som): AudioTrack? {
        val pcm = pcm16(amostras(som))
        var t: AudioTrack? = null
        return try {
            t = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(TAXA)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(pcm.size * 2)
                .build()
            if (t.write(pcm, 0, pcm.size) != pcm.size || t.state != AudioTrack.STATE_INITIALIZED) error("faixa recusada")
            t
        } catch (_: Exception) {
            runCatching { t?.release() }
            null
        }
    }

    /** Escala pentatônica maior (dó, ré, mi, sol, lá): razões da frequência, uma por categoria, na ordem da linha. */
    private val PENTATONICA = floatArrayOf(1f, 9f / 8f, 5f / 4f, 3f / 2f, 5f / 3f)

    /** A taxa de reprodução muda o tom: 1,5 = uma quinta acima. ANDAR e BORDA ficam no tom de sempre. */
    fun tom(som: Som, categoria: CruzLogica.Categoria?): Float =
        if (categoria == null || (som != Som.GRUPO && som != Som.ABRIR)) 1f
        else PENTATONICA[NA_CRUZ.indexOf(categoria).coerceAtLeast(0) % PENTATONICA.size]

    /**
     * Os 5 mundos que aparecem na cruz, na ordem da linha (Ferramentas · Assistir · Ouvir · Jogar · Aplicativos, 21/11/2026).
     * O Continuar saiu da linha (virou o 1º item de cada mundo): pelo número do enum, Aplicativos repetiria a nota das Ferramentas.
     */
    private val NA_CRUZ = CruzLogica.Categoria.entries - CruzLogica.Categoria.CONTINUAR

    /**
     * 40% mais baixo na noite da casa (casa dormindo). Porquê (vieses fase 1, item 5, 11/12/2026): era um relógio fixo
     * 22 h-7 h, um quarto horário de noite além do Não perturbe, do filtro e do teto de volume, que já seguem a
     * [br.paulo.tvlauncher.alarm.NoiteCasa]. Quem muda a noite da casa num lugar muda também os sons. [minuto] desde 0h.
     */
    fun volume(minuto: Int, inicio: Int, fim: Int): Float =
        if (br.paulo.tvlauncher.alarm.NightVolume.naNoite(minuto, inicio, fim)) VOLUME * 0.6f else VOLUME

    /** [volume] agora, com a noite da casa deste aparelho. */
    private fun volumeAgora(ctx: Context): Float {
        val c = java.util.Calendar.getInstance()
        val minuto = c.get(java.util.Calendar.HOUR_OF_DAY) * 60 + c.get(java.util.Calendar.MINUTE)
        return volume(minuto, br.paulo.tvlauncher.alarm.NoiteCasa.inicio(ctx), br.paulo.tvlauncher.alarm.NoiteCasa.fim(ctx))
    }

    /** Fora da HOME (ou sons desligados): solta as faixas (na linha delas; se ela nunca existiu, não há o que soltar). */
    fun soltar() {
        if (!maoLazy.isInitialized()) return
        mao.post {
            for (f in faixas.values) runCatching { f.release() }
            faixas.clear()
        }
    }

    /**
     * O desenho de cada som (puro, testável): ANDAR = toque curto e macio (1,5 kHz, 45 ms); GRUPO = dois tons subindo
     * (660 -> 990 Hz, 120 ms); ABRIR = acorde claro (880 + 1320 Hz, 140 ms); BORDA = toque grave e abafado (230 Hz, 70 ms).
     */
    fun amostras(s: Som): FloatArray {
        fun tom(ms: Int, decai: Double, vararg parciais: Pair<Double, Double>, f: (Double, Double) -> Double = { fr, _ -> fr }): FloatArray {
            val n = TAXA * ms / 1000
            val out = FloatArray(n)
            val ataque = TAXA * 0.004   // 4 ms de subida: sem estalo
            var fase = DoubleArray(parciais.size)
            for (i in 0 until n) {
                val t = i.toDouble() / TAXA
                val env = minOf(1.0, i / ataque) * exp(-t * decai)
                var v = 0.0
                for ((k, par) in parciais.withIndex()) {
                    fase[k] += 2 * PI * f(par.first, t) / TAXA
                    v += par.second * sin(fase[k])
                }
                out[i] = (v * env).toFloat()
            }
            // últimos 3 ms descem a zero (sem clique no fim)
            val fim = (TAXA * 0.003).toInt()
            for (i in 0 until minOf(fim, n)) out[n - 1 - i] *= i.toFloat() / fim
            return out
        }
        return when (s) {
            Som.ANDAR -> tom(45, 70.0, 1500.0 to 0.55, 3000.0 to 0.08)
            Som.GRUPO -> tom(120, 30.0, 660.0 to 0.5, 1320.0 to 0.06) { fr, t -> fr * (1 + 0.5 * minOf(1.0, t / 0.06)) }
            Som.ABRIR -> tom(140, 22.0, 880.0 to 0.4, 1320.0 to 0.28, 2640.0 to 0.04)
            Som.BORDA -> tom(70, 45.0, 230.0 to 0.6, 460.0 to 0.1)
        }
    }

    /** PCM 16 bits (o que a faixa estática recebe), cortado em -1..1. */
    fun pcm16(a: FloatArray): ShortArray = ShortArray(a.size) { (a[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
}
