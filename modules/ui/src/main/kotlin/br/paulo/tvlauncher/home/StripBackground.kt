package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import br.paulo.tvlauncher.DesignTokens
import br.paulo.tvlauncher.settings.Extras
import br.paulo.tvlauncher.image.Images
import br.paulo.tvlauncher.resources.R

/**
 * Fundo da barra única (Paulo, 24/11/2026: "coloca os 3 planos de fundo que você me mostrou, adota o Vale como padrão").
 *
 * Porquê: a barra única existe para deixar a tela livre para o fundo; com o grafite liso, o meio da tela ficava vazio.
 * Para quê: uma foto de paisagem escura (as três do estudo escolhas-home: Vale, Serra, Noite) atrás da Ilha e da barra.
 * Como: [choice] decide (sem escolha gravada: Vale, qualquer que seja o tema; "Do tema" no Ajuste fino volta ao fundo
 * do tema: Escuro, Galeria, Meu fundo, plugin). [PhotoBackground] desenha a foto com véus em cima (atrás da Ilha) e
 * embaixo (atrás da linha do mundo e dos cards), para o texto continuar legível.
 */
object StripBackground {
    const val KEY = "strip_bg"   // -1 = nunca escolhido; senão o índice de [Choice]

    /**
     * As escolhas, na ordem gravada (o índice vai para [KEY]: nunca reordenar). WEATHER ("Com o tempo", plano "Clima",
     * PR 4, 01/12/2026) entrou por último: uma versão antiga lê o 4 como Vale ([resolve]), então backup e migração seguem
     * funcionando. Ele não tem foto própria: a foto sai de [fotoAgora].
     */
    enum class Choice(val asset: String?, @androidx.annotation.StringRes val rotulo: Int) {
        VALE("fundos/vale.jpg", R.string.st_fundo_vale), SERRA("fundos/serra.jpg", R.string.st_fundo_serra),
        NOITE("fundos/noite.jpg", R.string.st_fundo_noite), THEME(null, R.string.st_fundo_tema),
        WEATHER(null, R.string.st_fundo_clima)
    }

    /** Os rótulos de todas as escolhas, na ordem dos índices (o Ajuste fino gira por esta lista). */
    val rotulos: List<Int> get() = Choice.entries.map { it.rotulo }

    /** Pura (teste na JVM): o índice gravado; nunca escolhido = Vale. */
    fun resolve(stored: Int): Choice = Choice.entries.getOrNull(stored) ?: Choice.VALE

    fun choice(ctx: Context): Choice = resolve(Extras.numero(ctx, KEY, -1))

    /** Gira a escolha ([passo] +1/-1), grava e devolve a nova. */
    fun next(ctx: Context, passo: Int): Choice {
        val n = Math.floorMod(choice(ctx).ordinal + passo, Choice.entries.size)
        Extras.definirNumero(ctx, KEY, n)
        return Choice.entries[n]
    }

    /**
     * A foto de cada cena do tempo (índice de [br.paulo.tvlauncher.weather.photoOf], que fica em `:weather` e não vê este
     * enum). Pura (teste na JVM).
     */
    fun photo(indice: Int): Choice = listOf(Choice.VALE, Choice.SERRA, Choice.NOITE).getOrElse(indice) { Choice.VALE }

    /** Até quando o clima salvo vale para escolher a foto: o mesmo limite que a HOME usa para mostrá-lo (3 h). */
    const val CLIMA_VALE_MS = 3 * 3600_000L

    /**
     * A cena de agora (pura: teste na JVM). Com [codigo] (>= 0), [br.paulo.tvlauncher.weather.sceneOf]. Sem ele (-1, ou
     * clima velho), o sol ainda decide (revisão do #825): de noite, NIGHT; de dia, UNKNOWN (fica a foto que estava), a
     * não ser que a de agora seja a Noite ([atual]): aí amanheceu e vira CLEAR_DAY (Vale), senão a Noite ficaria o dia todo.
     */
    fun sceneNow(codigo: Int, chovendo: Boolean, agoraMs: Long, lat: Double, lon: Double, eDia: Boolean,
                 atual: br.paulo.tvlauncher.weather.WeatherScene): br.paulo.tvlauncher.weather.WeatherScene {
        if (codigo >= 0) return br.paulo.tvlauncher.weather.sceneOf(codigo, chovendo, agoraMs, lat, lon, eDia)
        if (!br.paulo.tvlauncher.weather.Astronomia.eDia(agoraMs, lat, lon, eDia)) return br.paulo.tvlauncher.weather.WeatherScene.NIGHT
        return if (atual == br.paulo.tvlauncher.weather.WeatherScene.NIGHT) br.paulo.tvlauncher.weather.WeatherScene.CLEAR_DAY else br.paulo.tvlauncher.weather.WeatherScene.UNKNOWN
    }

    /** O código do clima salvo, ou -1 quando passou de [CLIMA_VALE_MS] (ou vem do futuro: relógio acertado). */
    fun codigoValido(codigo: Int, emMs: Long, agoraMs: Long): Int =
        if (codigo < 0 || ClockAge.elapsed(emMs, agoraMs) > CLIMA_VALE_MS || emMs > agoraMs + CLIMA_VALE_MS) -1 else codigo

    /**
     * A entrada da cena, já normalizada (revisão do #827): a leitura mais nova entre o clima salvo pela HOME
     * ([Prefs.CLIMA]) e a previsão do descanso ([savedInput]), com a regra de idade de [codigoValido]. Antes cada um
     * passava o seu (a HOME o último código da busca, que nunca envelhece; o descanso o topo da previsão, que some depois
     * de 90 min e caía no código cru do modelo; o vidro e o painel o salvo de 3 h), e duas entradas diferentes puxavam a
     * mesma cena para lados opostos: abrir o painel trocava a foto do descanso.
     */
    data class SceneInput(val codigo: Int, val chovendo: Boolean, val agoraMs: Long, val lat: Double, val lon: Double, val eDia: Boolean)

    /** Pura (teste na JVM): clima velho vira -1 e a chuva dele não conta mais. */
    fun normalizedInput(codigo: Int, chovendo: Boolean, emMs: Long, lat: Double, lon: Double, eDia: Boolean, agoraMs: Long): SceneInput {
        val c = codigoValido(codigo, emMs, agoraMs)
        return SceneInput(c, c >= 0 && chovendo, agoraMs, lat, lon, eDia)
    }

    /** Uma leitura do tempo para a cena: código, chuva e quando foi medida (hora do sistema). */
    data class Reading(val codigo: Int, val chovendo: Boolean, val emMs: Long)

    /**
     * Pura (teste na JVM): das leituras, a mais nova que ainda vale pela regra de [codigoValido]; nenhuma = sem dado
     * (-1). Revisão do #827: o clima salvo só é renovado pela HOME, que para no onPause; com o descanso no ar ele
     * envelhecia e a foto ficava presa (Serra até o pôr do sol). O descanso grava a previsão dele ([saveForecastReading])
     * e vale a mais nova das duas: todos continuam lendo a mesma entrada ([savedInput]), só que ela não fica velha.
     * Uma leitura do futuro (mais de [FUTURO_FOLGA_MS] à frente de [agoraMs]: gravada com o relógio adiantado, que o NTP
     * depois voltou) só vale quando não há nenhuma já medida; senão ela ganharia de todas as novas até o relógio
     * alcançá-la, e a foto ficaria presa por horas (revisão do #827).
     */
    fun newestReading(leituras: List<Reading>, agoraMs: Long): Reading {
        val validas = leituras.filter { codigoValido(it.codigo, it.emMs, agoraMs) >= 0 }
        val medidas = validas.filter { it.emMs <= agoraMs + FUTURO_FOLGA_MS }
        return medidas.ifEmpty { validas }.maxByOrNull { it.emMs } ?: Reading(-1, false, 0L)
    }

    /** Quanto à frente do relógio uma leitura ainda conta como já medida (diferença pequena entre processos e gravações). */
    const val FUTURO_FOLGA_MS = 5 * 60_000L

    /** A foto do tempo a partir do clima salvo, sem cena anterior (pura: teste na JVM). */
    fun photoFromSaved(codigo: Int, chovendo: Boolean, eDia: Boolean, lat: Double, lon: Double, emMs: Long, agoraMs: Long): Choice {
        val e = normalizedInput(codigo, chovendo, emMs, lat, lon, eDia, agoraMs)
        return photo(br.paulo.tvlauncher.weather.photoOf(sceneNow(e.codigo, e.chovendo, e.agoraMs, e.lat, e.lon, e.eDia, br.paulo.tvlauncher.weather.WeatherScene.UNKNOWN)))
    }

    /**
     * A cena que está valendo e desde quando ([desdeMono] = `SystemClock.elapsedRealtime()`, o mesmo em todos os processos),
     * e em qual boot ([boot] = `Settings.Global.BOOT_COUNT`; -1 = não se sabe).
     */
    data class Held(val cena: br.paulo.tvlauncher.weather.WeatherScene, val desdeMono: Long, val boot: Int = -1)

    /** Onde a cena fica guardada: nas prefs [PREFS_SCENE] na TV (vale para todos os processos), na memória nos testes. */
    interface HoldStore {
        fun read(): Held
        fun write(h: Held)
    }

    /** Guarda na memória (testes; dois [SceneHold] com o mesmo guarda são dois processos lendo o mesmo arquivo). */
    class MemoryHoldStore : HoldStore {
        @Volatile private var h = Held(br.paulo.tvlauncher.weather.WeatherScene.UNKNOWN, 0L)
        override fun read() = h
        override fun write(h: Held) { this.h = h }
    }

    /** Pura: o que estava gravado; nome desconhecido (versão nova que voltou atrás, arquivo estragado) = sem cena. */
    fun heldFrom(nome: String?, desdeMono: Long, boot: Int = -1): Held =
        Held(br.paulo.tvlauncher.weather.WeatherScene.entries.firstOrNull { it.name == nome } ?: br.paulo.tvlauncher.weather.WeatherScene.UNKNOWN, desdeMono, boot)

    /**
     * Pura (teste na JVM): um passo da cena. [antes] é o que está guardado, [e] a entrada normalizada e [agoraMono] o
     * `SystemClock.elapsedRealtime()` de agora. O relógio monotônico é do sistema (o mesmo no processo da HOME e no
     * `:player`) e não anda com o NTP; só recomeça do zero quando a TV reinicia. Gravado em outro boot = a espera conta
     * como cumprida (a foto não fica presa pelo tempo que faltava no boot antigo). Outro boot é [boot] diferente do
     * gravado (revisão do #827: um "desde" de 60 s do boot de ontem é MENOR que o relógio de hoje aos 90 s e passava por
     * este boot, prendendo a Noite de ontem 15 min numa manhã de sol); sem a contagem ([boot] -1), sobra o [desdeMono]
     * maior que agora.
     */
    fun advance(antes: Held, e: SceneInput, agoraMono: Long, boot: Int = -1): Held {
        val outroBoot = antes.desdeMono > agoraMono || (boot >= 0 && antes.boot != boot)
        val desde = if (outroBoot) agoraMono - br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS else antes.desdeMono
        val nova = sceneNow(e.codigo, e.chovendo, e.agoraMs, e.lat, e.lon, e.eDia, antes.cena)
        return if (br.paulo.tvlauncher.weather.shouldSwitch(antes.cena, nova, desde, agoraMono)) Held(nova, agoraMono, boot) else Held(antes.cena, desde, boot)
    }

    /**
     * A cena que vale em TODOS os processos (revisões do #825 e do #827): HOME, descanso, vidro das outras telas (também
     * as do `:player`: Filmes, Séries, Elenco, Mídia da rede, player) e /arte.jpg do painel. Uma cena, uma espera de
     * [br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS], guardada em [store] (na TV, as prefs [PREFS_SCENE], que o
     * `:player` lê e grava pelo dono, CrossProcessPrefs.kt). Antes ficava na memória de cada processo e o `:player`
     * nascia sem cena: a HOME segurava a Serra e Filmes mostrava o Vale.
     */
    class SceneHold(private val store: HoldStore = MemoryHoldStore()) {
        val cena: br.paulo.tvlauncher.weather.WeatherScene get() = store.read().cena
        /** Oferece o tempo de agora ([e], já normalizado); devolve a cena que fica valendo e grava se ela mudou. */
        fun offer(e: SceneInput, agoraMono: Long, boot: Int = -1): br.paulo.tvlauncher.weather.WeatherScene = synchronized(TRAVA) {
            val antes = store.read()
            val depois = advance(antes, e, agoraMono, boot)
            if (depois != antes) store.write(depois)
            depois.cena
        }
    }
    /** Uma trava para todos os [SceneHold] do processo (entre processos, o dono das prefs ordena as gravações). */
    private val TRAVA = Any()

    /** As prefs da cena (fora do backup: o relógio monotônico é desta TV e deste boot). */
    const val PREFS_SCENE = "weather_scene"
    private const val KEY_SCENE = "scene"
    private const val KEY_SINCE = "since_mono"
    private const val KEY_BOOT = "boot"
    /** A leitura da previsão do descanso ([saveForecastReading]): código, chuva e quando foi buscada. */
    private const val KEY_FORECAST_CODE = "forecast_code"
    private const val KEY_FORECAST_RAIN = "forecast_rain"
    private const val KEY_FORECAST_AT = "forecast_at"

    /** [HoldStore] das prefs [PREFS_SCENE]. Pelo contexto do app: no `:player` passa pelo dono (LauncherApp). */
    private class PrefsHoldStore(private val p: android.content.SharedPreferences) : HoldStore {
        override fun read() = heldFrom(p.getString(KEY_SCENE, null), p.getLong(KEY_SINCE, 0L), p.getInt(KEY_BOOT, -1))
        override fun write(h: Held) { p.edit().putString(KEY_SCENE, h.cena.name).putLong(KEY_SINCE, h.desdeMono).putInt(KEY_BOOT, h.boot).apply() }
    }

    /** Quantas vezes a TV ligou (`Settings.Global.BOOT_COUNT`); -1 quando o sistema não diz. */
    fun bootCount(ctx: Context): Int =
        runCatching { android.provider.Settings.Global.getInt(app(ctx).contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1) }.getOrDefault(-1)

    /** O contexto do app: no `:player`, as prefs dele vêm do dono (CrossProcessPrefs.kt), frescas a cada gravação. */
    private fun app(ctx: Context): Context = ctx.applicationContext ?: ctx

    private fun prefsClima(ctx: Context) = app(ctx).getSharedPreferences(br.paulo.tvlauncher.Prefs.CLIMA, Context.MODE_PRIVATE)

    /** A cena guardada da TV (a mesma em todos os processos). */
    fun sceneHold(ctx: Context): SceneHold = SceneHold(PrefsHoldStore(app(ctx).getSharedPreferences(PREFS_SCENE, Context.MODE_PRIVATE)))

    /**
     * O descanso (SleepingHome) guarda a leitura da previsão que ele buscou, quando ela é a dele (o clima salvo pela HOME
     * já passou dos 90 min do topo). Fica nas prefs [PREFS_SCENE], fora do clima da HOME: o "em" de lá diz quando a
     * HOME mediu temperatura, umidade e a linha da chuva, e não pode mentir.
     */
    fun saveForecastReading(ctx: Context, codigo: Int, chovendo: Boolean, emMs: Long) {
        if (codigo < 0 || emMs <= 0L) return
        app(ctx).getSharedPreferences(PREFS_SCENE, Context.MODE_PRIVATE).edit()
            .putInt(KEY_FORECAST_CODE, codigo).putBoolean(KEY_FORECAST_RAIN, chovendo).putLong(KEY_FORECAST_AT, emMs).apply()
    }

    /**
     * A entrada única de todos: a leitura mais nova que ainda vale ([newestReading]) entre o clima salvo pela HOME e a
     * previsão do descanso ([saveForecastReading]), normalizada ([normalizedInput]).
     */
    fun savedInput(ctx: Context, agoraMs: Long): SceneInput {
        val c = prefsClima(ctx)
        val p = app(ctx).getSharedPreferences(PREFS_SCENE, Context.MODE_PRIVATE)
        val r = newestReading(listOf(
            Reading(c.getInt("codigo", -1), c.getBoolean("chovendo", false), c.getLong("em", 0L)),
            Reading(p.getInt(KEY_FORECAST_CODE, -1), p.getBoolean(KEY_FORECAST_RAIN, false), p.getLong(KEY_FORECAST_AT, 0L))), agoraMs)
        return normalizedInput(r.codigo, r.chovendo, r.emMs,
            c.getFloat("lat", br.paulo.tvlauncher.Config.LATITUDE.toFloat()).toDouble(),
            c.getFloat("lon", br.paulo.tvlauncher.Config.LONGITUDE.toFloat()).toDouble(),
            c.getBoolean("eDia", true), agoraMs)
    }

    /**
     * Quem mostra a foto avisa que o relógio andou ([e], da HOME a cada minuto ou do descanso): a cena anda e volta a
     * foto. Só a hora sai de [e]; o clima é o salvo ([savedInput]: HOME ou previsão do descanso, a mais nova), o mesmo do
     * vidro e do painel. O código e a chuva de [e] não entram: eram a entrada que divergia.
     */
    fun observe(ctx: Context, e: EstadoCeu): Choice = fotoAgora(ctx, Choice.WEATHER, e.agoraMs) ?: Choice.VALE

    /**
     * A foto que está valendo agora: a própria escolha; com "Com o tempo", a da cena guardada, alimentada pelo clima
     * salvo ([savedInput]); "Do tema" dá null (não é foto). Quem mostra a foto da barra (a barra, o descanso, o vidro das
     * outras telas, o /arte.jpg do painel, a primeira foto do [PhotoBackground]) passa por aqui, para todos mostrarem a mesma.
     */
    fun fotoAgora(ctx: Context, escolha: Choice = choice(ctx), agoraMs: Long = System.currentTimeMillis(),
                  agoraMono: Long = android.os.SystemClock.elapsedRealtime()): Choice? = when (escolha) {
        Choice.THEME -> null
        Choice.WEATHER -> photo(br.paulo.tvlauncher.weather.photoOf(sceneHold(ctx).offer(savedInput(ctx, agoraMs), agoraMono, bootCount(ctx))))
        else -> escolha
    }

    /** "Novo fundo agora": a próxima das três fotos (não passa pelo "do tema"). */
    fun nextPhoto(atual: Choice): Choice = Choice.entries[(atual.ordinal + 1) % 3]
}

/** A foto de fundo da barra única, com véus de leitura. Lê o arquivo fora da tela ([emSegundoPlano]). */
class PhotoBackground(ctx: Context, private var escolha: StripBackground.Choice,
                      private val emSegundoPlano: (() -> Unit) -> Unit) : View(ctx), FundoVivo {
    /**
     * A foto lida, só até virar a [pronta] (04/12/2026): depois ela é largada. Na Sala a foto (1599x899 em RGB_565, 2,9 MB)
     * ficava viva ao lado da imagem pronta (5,8 MB) sem ser desenhada (EXTRAS leveza: home/StripBackground 8,9 MB).
     */
    private var foto: Bitmap? = null
    /** A foto mostrada: a própria [escolha], ou, com "Com o tempo", a da cena atual (Vale, Serra ou Noite). */
    private var mostrada: StripBackground.Choice? = StripBackground.fotoAgora(ctx, escolha)
    /** A foto mostrada agora (teste de telas). */
    val fotoMostrada: StripBackground.Choice? get() = mostrada
    /**
     * A imagem pronta de antes, que some aos poucos quando a nova chega (troca com esmaecer, bloco 5). É a pronta, com os
     * véus: misturar as duas prontas dá o mesmo que pôr os véus sobre a mistura das fotos (o véu é igual nas duas).
     */
    private var anterior: Bitmap? = null
    private var mistura = 1f

    /** Larga a foto e a anterior (a view já saiu da tela): 8 MB que o descanso não precisa segurar atrás da mídia. */
    override fun soltar() { foto = null; anterior = null; pronta = null; mistura = 1f }
    private val pinta = Paint(Paint.FILTER_BITMAP_FLAG)
    private val pintaNova = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veu = Paint()
    private val origem = Rect()
    private val destino = RectF()

    init { carregar() }

    private fun carregar() {
        val pedida = mostrada
        val asset = pedida?.asset ?: return
        emSegundoPlano {
            val b = runCatching { context.assets.open(asset).use { Images.decodeStream("home/StripBackground", it, null, BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.RGB_565 }) } }.getOrNull()
            post {
                // Duas leituras podem correr juntas (no descanso o fundo usa várias linhas): uma foto que já não é a
                // pedida chega e é descartada, senão a de antes podia ficar na tela com [mostrada] dizendo outra.
                if (pedida != mostrada) return@post
                recarregando = false
                if (b == null) { foto = null; pronta = null; anterior = null; mistura = 1f; invalidate(); return@post }
                // a primeira entra direto; as outras esmaecem por cima da de antes (600 ms)
                val antes = pronta
                if (antes == null) { foto = b; invalidate(); return@post }
                anterior = antes; pronta = null; foto = b; mistura = 0f
                android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = TROCA_MS
                    addUpdateListener { mistura = it.animatedValue as Float; invalidate() }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(a: android.animation.Animator) { anterior = null; mistura = 1f; invalidate() }
                    })
                }.start()
            }
        }
    }

    /**
     * "Com o tempo" (plano "Clima", PR 4): a HOME chama a cada minuto e a cada clima novo, o descanso também; a cena sai
     * do clima salvo ([StripBackground.savedInput]), não do código de [e] (revisão do #827: entrada única).
     * A foto só troca quando a cena muda e já ficou [br.paulo.tvlauncher.weather.WeatherScene.SEGURA_MS] na tela
     * (sem dado: fica a última); a troca reusa o esmaecer de [TROCA_MS]. As outras escolhas não dependem do tempo.
     */
    override fun atualizar(e: EstadoCeu) {
        if (escolha != StripBackground.Choice.WEATHER) return
        val f = StripBackground.observe(context, e)   // a cena da TV, do clima salvo (a mesma do vidro e do painel)
        if (f == mostrada) return
        mostrada = f
        carregar()
    }

    override fun proximo(): Boolean {
        if (escolha == StripBackground.Choice.WEATHER) return false   // a foto segue o tempo: "Novo fundo agora" não troca
        escolha = StripBackground.nextPhoto(escolha)
        mostrada = escolha
        Extras.definirNumero(context, StripBackground.KEY, escolha.ordinal)
        carregar()
        return true
    }

    /** centerCrop da foto [img] na tela inteira. */
    private fun recortar(c: Canvas, img: Bitmap, w: Float, h: Float, p: Paint) {
        val escala = maxOf(w / img.width, h / img.height)
        val vw = (w / escala).toInt(); val vh = (h / escala).toInt()
        val x0 = (img.width - vw) / 2; val y0 = (img.height - vh) / 2
        origem.set(x0, y0, x0 + vw, y0 + vh); destino.set(0f, 0f, w, h)
        c.drawBitmap(img, origem, destino, p)
    }

    private companion object { const val TROCA_MS = 600L; const val MAX_REFEITAS = 4 }

    private fun noite(alfa: Int) = (alfa shl 24) or (DesignTokens.NIGHT and 0xFFFFFF)

    /**
     * Imagem pronta (30/11/2026, otimização geral): a HOME parada pintava foto + 2 véus de tela cheia a cada quadro
     * (~10-14 ms de placa de vídeo na Sala, mediana 19-23 ms por quadro andando na barra). Agora foto e véus são pintados
     * UMA vez numa imagem do tamanho do recorte da foto (1600x900 na TV) e cada quadro só desenha essa imagem esticada,
     * como já se fazia com a foto. A troca com esmaecer desenha direto.
     * Mesmo jeito do GlassDrawable (#737).
     */
    private var pronta: Bitmap? = null
    /** Tamanho da view quando a [pronta] foi feita: outra proporção pede a foto de novo ([recarregar]). */
    private var prontaW = 0
    private var prontaH = 0
    private var refeitas = 0
    private var recarregando = false
    private val destinoPronta = RectF()

    override fun onDraw(c: Canvas) {
        foto?.let { img -> fazerPronta(img)?.let { pronta = it; foto = null; levarParaPlaca(it) } }
        val b = pronta
        if (b == null) { desenharDireto(c); return }
        if (outraProporcao()) recarregar()
        destinoPronta.set(0f, 0f, width.toFloat(), height.toFloat())
        val antes = anterior
        if (antes != null) {
            c.drawBitmap(antes, null, destinoPronta, pinta)
            pintaNova.alpha = (mistura * 255).toInt()
            c.drawBitmap(b, null, destinoPronta, pintaNova)
        } else c.drawBitmap(b, null, destinoPronta, pinta)
    }

    /**
     * A pronta só na placa de vídeo (04/12/2026, memória da HOME). Desenhada, ela existe duas vezes: os pixels na memória
     * do app (5,8 MB na Sala, EXTRAS leveza) e a textura que a RenderThread sobe para desenhar. Uma cópia HARDWARE vive só
     * na placa; trocada, a de software é largada e o coletor devolve os 5,8 MB. Mesma imagem, mesma cara.
     * Fora da thread da tela (a cópia sobe a imagem para a placa). Só com aceleração: uma imagem HARDWARE não desenha num
     * Canvas de software (o teste de telas, Robolectric, desenha assim e fica com a de software).
     */
    private fun levarParaPlaca(b: Bitmap) {
        if (!isHardwareAccelerated || "fundo_gpu" in HomeDrawDebug.desligadas) return
        emSegundoPlano {
            val gpu = runCatching { Images.copy("home/StripBackground", b, Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return@emSegundoPlano
            // Outra pronta no meio (foto nova, outro tamanho): esta cópia já não serve e fica para o coletor.
            post { if (pronta === b) { pronta = gpu; invalidate() } }
        }
    }

    /** A view mudou de proporção depois da pronta (mais de 1%): esticar entortaria a foto. */
    private fun outraProporcao(): Boolean {
        if (width <= 0 || height <= 0 || prontaW <= 0 || prontaH <= 0) return false
        return kotlin.math.abs(width.toFloat() / height - prontaW.toFloat() / prontaH) > 0.01f * prontaW / prontaH
    }

    /** Lê a foto de novo para refazer a pronta no tamanho novo (no máximo [MAX_REFEITAS] vezes; depois fica esticada). */
    private fun recarregar() {
        if (recarregando || refeitas >= MAX_REFEITAS) return
        refeitas++; recarregando = true
        carregar()
    }

    /** A imagem pronta da foto [img] no tamanho atual; null = desenhar direto (sem tamanho ou sem memória). */
    private fun fazerPronta(img: Bitmap): Bitmap? {
        if (width <= 0 || height <= 0) return null
        val escala = maxOf(width.toFloat() / img.width, height.toFloat() / img.height)
        val pw = (width / escala).toInt().coerceIn(1, img.width); val ph = (height / escala).toInt().coerceIn(1, img.height)
        val b = runCatching { Images.create("home/StripBackground", pw, ph, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        val cc = Canvas(b)
        cc.scale(pw / width.toFloat(), ph / height.toFloat())
        desenharFoto(cc, img)
        // O desenho começa com a cor da noite cheia, então a imagem é opaca; marcada assim, a placa de vídeo copia a tela
        // cheia sem misturar com o que está atrás (04/12/2026, mesma cara: PhotoBackgroundBakedTest.fundoOpacoMesmaCara).
        b.setHasAlpha(false)
        prontaW = width; prontaH = height
        return b
    }

    /**
     * O desenho de sempre (foto e véus de leitura), direto no [c]: só quando a pronta não deu para fazer, e no teste que
     * compara os dois. A troca com esmaecer fica para a pronta (aqui a foto nova entra de uma vez).
     */
    fun desenharDireto(c: Canvas) {
        val img = foto
        if (img == null) { c.drawColor(DesignTokens.NIGHT); return }
        desenharFoto(c, img)
    }

    /** Foto [img] recortada na tela inteira e os véus de cima e de baixo, sobre o Noite. A imagem pronta é feita com ele. */
    private fun desenharFoto(c: Canvas, img: Bitmap) {
        val w = width.toFloat(); val h = height.toFloat()
        c.drawColor(DesignTokens.NIGHT)
        recortar(c, img, w, h, pinta)
        // Véu de cima (atrás da Ilha) e de baixo (atrás da linha do mundo, que começa a 76% da altura, e dos cards).
        veu.shader = LinearGradient(0f, 0f, 0f, h * 0.28f, noite(0x8C), noite(0), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h * 0.28f, veu)
        veu.shader = LinearGradient(0f, h * 0.45f, 0f, h * 0.8f, noite(0), noite(0xD9), Shader.TileMode.CLAMP)
        c.drawRect(0f, h * 0.45f, w, h, veu)
        veu.shader = null
    }
}

/**
 * O fundo das outras telas quando a HOME é a barra única: a MESMA foto da barra, borrada e escurecida (coerência das
 * telas, proposta A "Vidro da paisagem", 24/11/2026).
 * Porquê: saindo da barra para Configurações, Rádio ou Despertador, o fundo virava grafite liso e parecia outro app.
 * Para quê: a pessoa sente que continua no mesmo lugar; o borrão e o véu deixam o texto tão legível quanto no grafite.
 * Como: lê a foto em 1/8 do tamanho (200 x 112), borra com 3 passadas de caixa (fica perto de um desfoque gaussiano) e
 * guarda numa cache por foto; cada tela só desenha o bitmap esticado com filtro e o véu Noite por cima.
 */
object GlassBackground {
    /** Véu Noite por cima da foto borrada: 70% segura o contraste do texto creme (medido nas telas). */
    const val VEU = 0xB3
    private const val REDUCAO = 8
    private const val RAIO = 3
    private const val PASSADAS = 3
    private val cache = HashMap<StripBackground.Choice, Bitmap>()
    private val nitidas = HashMap<StripBackground.Choice, Bitmap>()

    /** Onde a gaveta começa, em fração da altura da tela: a foto fica livre acima disso (Paulo escolheu, 24/11/2026). */
    const val GAVETA_TOPO = 0.36f

    /**
     * O fundo da Gaveta (proposta B): a foto NÍTIDA (metade do tamanho, 800 x 450, em RGB 565: ~700 KB) com o véu de cima
     * (atrás da pílula) e o véu Noite que vira painel a partir de [GAVETA_TOPO]. Null quando não há foto.
     */
    fun drawer(ctx: Context): android.graphics.drawable.Drawable? = nitida(ctx)?.let { GlassDrawable(it, gaveta = true) }

    /**
     * O fundo do jeito Barra (proposta C) nas telas de entrada: a mesma foto nítida da Gaveta, livre na metade de cima e
     * escurecendo para o Noite embaixo, atrás da fileira de cards (como a HOME). Null quando não há foto.
     */
    fun strip(ctx: Context): android.graphics.drawable.Drawable? = nitida(ctx)?.let { GlassDrawable(it, barra = true) }

    /**
     * O fundo de toda tela desde 26/11/2026 (Paulo aprovou a prévia "Arte com véu"): a foto nítida inteira sob um véu
     * Noite em degradê, mais leve no alto e firme embaixo, o mesmo das Fileiras. Null quando não há foto.
     */
    fun veiled(ctx: Context): android.graphics.drawable.Drawable? = nitida(ctx)?.let { GlassDrawable(it, tudo = true) }

    /** A foto da barra em metade do tamanho (800 x 450, RGB 565: ~700 KB), guardada só a da escolha atual. */
    private fun nitida(ctx: Context): Bitmap? {
        val escolha = StripBackground.fotoAgora(ctx) ?: return null   // "Com o tempo": a foto da cena, como na barra
        val asset = escolha.asset ?: return null
        return synchronized(nitidas) {
            nitidas[escolha] ?: runCatching {
                ctx.assets.open(asset).use {
                    Images.decodeStream("home/StripBackground", it, null, BitmapFactory.Options().apply { inSampleSize = 2; inPreferredConfig = Bitmap.Config.RGB_565 })
                }
            }.getOrNull()?.also { nitidas.clear(); nitidas[escolha] = it }
        }
    }

    /** O fundo de vidro, ou null quando a HOME não é a barra ou o fundo da barra não é foto (aí fica o grafite). */
    fun of(ctx: Context): android.graphics.drawable.Drawable? {
        val escolha = StripBackground.fotoAgora(ctx) ?: return null
        val asset = escolha.asset ?: return null
        val bmp = synchronized(cache) {
            cache[escolha] ?: runCatching {
                ctx.assets.open(asset).use {
                    Images.decodeStream("home/StripBackground", it, null, BitmapFactory.Options().apply { inSampleSize = REDUCAO })
                }
            }.getOrNull()?.let { borrar(it) }?.also { cache[escolha] = it }
        } ?: return null
        return GlassDrawable(bmp)
    }

    /**
     * Deixa pronta, no fundo, a foto que a próxima tela vai pedir (caça 03/12/2026). Sem isto a primeira tela do processo,
     * a primeira depois de um aperto de memória ([soltar]) ou de uma troca de cena do "Com o tempo" lia o JPEG do asset
     * (e borrava, no Vidro) no onCreate, na thread da tela. Chamado a cada tela nossa que começa (LauncherApp): com a foto
     * já guardada custa só a escolha e a busca no mapa.
     */
    fun aquecer(ctx: Context) {
        val app = ctx.applicationContext
        br.paulo.tvlauncher.Fundo.rodar("fundo-aquecer") {
            nitida(app)
            if (ScreenStyle.of(app) == ScreenStyle.GLASS) of(app)
        }
    }

    /**
     * Memória apertada (LauncherApp.onTrimMemory, refatoração G etapa 5, 02/12/2026): esquece as fotos guardadas. Só solta
     * a referência, NUNCA recycle(): o [GlassDrawable] de uma tela aberta segura o bitmap dele e continua desenhando; a
     * próxima tela lê do asset de novo ([of]/[nitida] refazem quando falta).
     */
    fun soltar() {
        synchronized(cache) { cache.clear() }
        synchronized(nitidas) { nitidas.clear() }
    }

    /** Desfoque de caixa separável, [PASSADAS] vezes, num bitmap pequeno. Devolve um bitmap novo (o original é solto). */
    private fun borrar(b: Bitmap): Bitmap {
        val w = b.width; val h = b.height
        val px = IntArray(w * h); b.getPixels(px, 0, w, 0, 0, w, h)
        repeat(PASSADAS) { caixa(px, w, h, RAIO) }
        return Images.create("home/StripBackground", px, w, h, Bitmap.Config.ARGB_8888).also { if (it !== b) b.recycle() }
    }

    /** Uma passada de caixa (horizontal e depois vertical) com borda presa. Puro sobre o vetor: testável. */
    fun caixa(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        fun passo(origem: IntArray, destino: IntArray, n: Int, linhas: Int, idx: (Int, Int) -> Int) {
            for (l in 0 until linhas) for (i in 0 until n) {
                var a = 0; var rr = 0; var g = 0; var bb = 0
                for (k in -r..r) {
                    val c = origem[idx(l, (i + k).coerceIn(0, n - 1))]
                    a += c ushr 24; rr += c shr 16 and 0xFF; g += c shr 8 and 0xFF; bb += c and 0xFF
                }
                val q = 2 * r + 1
                destino[idx(l, i)] = (a / q shl 24) or (rr / q shl 16) or (g / q shl 8) or (bb / q)
            }
        }
        passo(px, tmp, w, h) { l, i -> l * w + i }
        passo(tmp, px, h, w) { l, i -> i * w + l }
    }
}

/** Desenha a foto borrada em "centerCrop" com filtro e o véu Noite por cima. Opaco. */
class GlassDrawable(private val foto: Bitmap, private val gaveta: Boolean = false, val barra: Boolean = false,
                    private val tudo: Boolean = false) : android.graphics.drawable.Drawable() {
    private val pinta = Paint(Paint.FILTER_BITMAP_FLAG)
    private val veu = Paint().apply { color = (GlassBackground.VEU shl 24) or (DesignTokens.NIGHT and 0xFFFFFF) }
    private val origem = Rect()
    private val destino = RectF()

    /**
     * Imagem pronta (30/11/2026, #714): foto + véus pintados UMA vez, no tamanho do recorte da foto (~800 x 450, ~1,4 MB),
     * e cada quadro desenha só ela. Antes eram 3-4 camadas de tela cheia por quadro, e o Chromecast não dá conta: na
     * Sala a Rádio ia a 61 ms por quadro; sem o fundo e o véu da coluna, 11 ms. A foto sai igual (o recorte é copiado
     * 1:1 e ampliado como antes); só os degradês são feitos na resolução da foto (SinglePassBackgroundTest mede).
     */
    private var pronta: Bitmap? = null
    private val pintaPronta = Paint(Paint.FILTER_BITMAP_FLAG)
    /** Trocas de tamanho da imagem pronta; um tamanho que muda o tempo todo (animação) volta a pintar direto. */
    private var refeitas = 0

    /**
     * O que vai por cima, dentro da imagem pronta, nas coordenadas da tela (0..w, 0..h). A CruzOuvir põe aqui o véu da
     * coluna enquanto não há arte do que toca entre o fundo e ele: uma camada de tela cheia a menos por quadro.
     */
    var sobre: ((Canvas, Float, Float) -> Unit)? = null
        set(v) { if (field !== v) { field = v; pronta = null; invalidateSelf() } }

    override fun draw(c: Canvas) {
        val w = bounds.width(); val h = bounds.height()
        if (w <= 0 || h <= 0) return
        recortar(w.toFloat(), h.toFloat())
        // No tamanho do recorte, a foto nítida (800 x 450) é copiada 1:1 e ampliada como antes. A foto do Vidro (borrada,
        // 1/8) é pequena demais para os degradês: aí a imagem pronta fica com metade da tela.
        val cheia = origem.width() >= w / 4
        val pw = if (cheia) origem.width() else (w + 1) / 2; val ph = if (cheia) origem.height() else (h + 1) / 2
        var b = pronta
        if (b == null || b.width != pw || b.height != ph || b.isRecycled) {
            if (b != null && (b.width != pw || b.height != ph)) refeitas++
            if (refeitas > MAX_REFEITAS || pw <= 0 || ph <= 0) { pintar(c, w.toFloat(), h.toFloat()); sobreDireto(c, w, h); return }
            b = Images.create("home/StripBackground", pw, ph, Bitmap.Config.ARGB_8888)
            val cc = Canvas(b)
            cc.scale(pw / w.toFloat(), ph / h.toFloat()); cc.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            pintar(cc, w.toFloat(), h.toFloat())
            sobreDireto(cc, w, h)
            pronta = b
        }
        c.drawBitmap(b, null, bounds, pintaPronta)
    }

    private fun sobreDireto(c: Canvas, w: Int, h: Int) {
        val f = sobre ?: return
        c.save(); c.translate(bounds.left.toFloat(), bounds.top.toFloat()); f(c, w.toFloat(), h.toFloat()); c.restore()
    }

    /** O pedaço da foto que cobre a tela ("centerCrop"). */
    private fun recortar(w: Float, h: Float) {
        val escala = maxOf(w / foto.width, h / foto.height)
        val vw = (w / escala).toInt().coerceAtMost(foto.width); val vh = (h / escala).toInt().coerceAtMost(foto.height)
        val x0 = (foto.width - vw) / 2; val y0 = (foto.height - vh) / 2
        origem.set(x0, y0, x0 + vw, y0 + vh)
    }

    /** O desenho de antes (foto recortada + véu do modo), em [c] nas coordenadas de [bounds]. */
    private fun pintar(c: Canvas, w: Float, h: Float) {
        destino.set(bounds)
        // O Noite por baixo só aparece se a foto tiver transparência: a foto cobre a tela toda (recorte que preenche).
        // Era uma camada de tela cheia a mais em todo quadro (30/11/2026, Rádio/Jogos a ~30 quadros/s na Sala;
        // SinglePassBackgroundTest confere que o pixel não muda).
        if (foto.hasAlpha()) c.drawColor(DesignTokens.NIGHT)
        c.drawBitmap(foto, origem, destino, pinta)
        if (barra) { barra(c, h); return }
        if (tudo) { veuInteiro(c, h); return }
        if (!gaveta) { c.drawRect(destino, veu); return }
        // Gaveta: véu de cima atrás da pílula (como na barra) e o painel Noite que sobe um pouco antes do conteúdo.
        val t = bounds.top.toFloat()
        val topo = t + h * GlassBackground.GAVETA_TOPO
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        degrade.shader = LinearGradient(0f, t, 0f, t + h * 0.22f, (0x8C shl 24) or noite, noite, Shader.TileMode.CLAMP)
        c.drawRect(bounds.left.toFloat(), t, bounds.right.toFloat(), t + h * 0.22f, degrade)
        degrade.shader = LinearGradient(0f, topo - h * 0.16f, 0f, topo + h * 0.04f, noite, (0xF2 shl 24) or noite, Shader.TileMode.CLAMP)
        c.drawRect(bounds.left.toFloat(), topo - h * 0.16f, bounds.right.toFloat(), bounds.bottom.toFloat(), degrade)
        degrade.shader = null
    }
    private val degrade = Paint()

    /** Barra: véu de cima atrás do título e da pílula; embaixo a foto escurece até o Noite atrás dos cards. */
    private fun barra(c: Canvas, h: Float) {
        val t = bounds.top.toFloat(); val l = bounds.left.toFloat(); val r = bounds.right.toFloat()
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        degrade.shader = LinearGradient(0f, t, 0f, t + h * 0.26f, (0x99 shl 24) or noite, noite, Shader.TileMode.CLAMP)
        c.drawRect(l, t, r, t + h * 0.26f, degrade)
        degrade.shader = LinearGradient(0f, t + h * BARRA_DEGRADE, 0f, t + h * BARRA_ESCURO, noite, (0xE6 shl 24) or noite, Shader.TileMode.CLAMP)
        c.drawRect(l, t + h * BARRA_DEGRADE, r, bounds.bottom.toFloat(), degrade)
        degrade.shader = null
    }
    /**
     * Véu da tela inteira (prévia aprovada 26/11/2026): Noite a 55% no alto, 62% a um terço, 85% a 62% e pleno embaixo.
     * O texto nunca fica sobre a foto crua; a montanha aparece no meio, como nas Fileiras.
     */
    private fun veuInteiro(c: Canvas, h: Float) {
        val t = bounds.top.toFloat()
        val noite = DesignTokens.NIGHT and 0xFFFFFF
        degrade.shader = LinearGradient(0f, t, 0f, t + h,
            intArrayOf((0x8C shl 24) or noite, (0x9E shl 24) or noite, (0xD9 shl 24) or noite, (0xFF shl 24) or noite),
            floatArrayOf(0f, 0.35f, 0.62f, 1f), Shader.TileMode.CLAMP)
        c.drawRect(bounds.left.toFloat(), t, bounds.right.toFloat(), bounds.bottom.toFloat(), degrade)
        degrade.shader = null
    }

    private companion object {
        const val MAX_REFEITAS = 4
        /** Onde a foto começa a escurecer e onde chega ao Noite quase pleno (fração da altura), no jeito Barra. */
        const val BARRA_DEGRADE = 0.38f
        const val BARRA_ESCURO = 0.70f
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(cf: android.graphics.ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = android.graphics.PixelFormat.OPAQUE
}
