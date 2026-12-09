package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import br.paulo.tvlauncher.settings.Extras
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

// O vidro das outras telas (GlassBackground, GlassDrawable): GlassBackground.kt (Refatoração G, fase 5).
