package br.paulo.tvlauncher.weather

import br.paulo.tvlauncher.ClockAge
import android.content.Context
import br.paulo.tvlauncher.Prefs

/**
 * O clima que a HOME guarda a cada busca (refatoração G, HOME passo 3, 02/12/2026: saiu da MainActivity sem mudar
 * nada). A previsão aberta por voz ("Boletim do Tempo"), o protetor de tela, o descanso, o fundo "Com o tempo", o
 * painel e o MCP não buscam: leem estas chaves (por aqui, desde 02/12/2026; ninguém mais abre as prefs para ler o clima) das prefs "clima" ([Prefs.CLIMA]; o que é cache e o que é escolha da
 * pessoa: [WeatherPrefs]).
 */
object SavedWeather {
    /** Grava [r] com a hora de agora. [idioma] = a língua da linha pronta (`linha` é texto nesse idioma). */
    fun save(ctx: Context, r: ClimaFontes.Resultado, idioma: String, agora: Long = System.currentTimeMillis()) {
        ctx.getSharedPreferences(Prefs.CLIMA, Context.MODE_PRIVATE).edit()
            .putInt("temp", r.temp).putBoolean("chovendo", r.chovendo).putBoolean("chuva_agora", r.chuvaAgora)
            .putInt("codigo", r.codigo).putBoolean("eDia", r.eDia)
            .putInt("umidade", r.umidade ?: -1).putInt("chuva", r.chuvaHoje)
            .putInt("max", r.max).putInt("min", r.min)   // máxima e mínima de hoje: a barra do protetor mostra
            .apply {
                val a = r.amanha
                if (a != null) {   // previsão de amanhã: a ilha à noite (TomorrowLine)
                    val (aMax, aMin, aCod, aChuva) = a
                    putInt("amanha_max", aMax).putInt("amanha_min", aMin).putInt("amanha_codigo", aCod).putInt("amanha_chuva", aChuva)
                } else {
                    remove("amanha_max").remove("amanha_min").remove("amanha_codigo").remove("amanha_chuva")
                }
            }
            .putFloat("lat", r.ponto.lat.toFloat()).putFloat("lon", r.ponto.lon.toFloat())
            .putString("linha", r.linha)
            .putInt("chance", if (r.chovendo) -1 else r.picoChuva)   // a chance curta da linha (mostrarChance)
            .putString("horas", r.horas)   // próximas horas: o céu da noite confere se estará limpo
            .putString("idioma", idioma)
            .putLong("em", agora).apply()
    }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(Prefs.CLIMA, Context.MODE_PRIVATE)

    /** Quando o clima guardado foi buscado (ms; 0 = nunca). */
    fun savedAt(ctx: Context): Long = prefs(ctx).getLong("em", 0)

    /** A língua da linha guardada (null = nada guardado). */
    fun language(ctx: Context): String? = prefs(ctx).getString("idioma", null)

    /** Umidade guardada (%; -1 = a fonte não deu). */
    fun humidity(ctx: Context): Int = prefs(ctx).getInt("umidade", -1)

    /** O lugar da última busca; sem busca, a reserva de [WeatherConfig] (o lugar do build ou o achado depois). */
    fun place(ctx: Context): Pair<Double, Double> {
        val c = prefs(ctx)
        return c.getFloat("lat", WeatherConfig.LATITUDE.toFloat()).toDouble() to c.getFloat("lon", WeatherConfig.LONGITUDE.toFloat()).toDouble()
    }

    /** O lugar da última busca, sem reserva: null se nunca buscou (o painel mostra "usado" só quando houve busca). */
    fun savedPlace(ctx: Context): Pair<Double, Double>? {
        val c = prefs(ctx)
        if (!c.contains("lat")) return null
        return c.getFloat("lat", 0f).toDouble() to c.getFloat("lon", 0f).toDouble()
    }

    /**
     * A medida de agora como foi gravada (sem regra de idade: cada leitor tem a sua). [codigo] e [umidade] ficam crus
     * (-1 = a fonte não deu), [temp] é null só se a chave nem existe. null = a HOME nunca buscou ("em" ausente).
     */
    class Now(val em: Long, val temp: Int?, val chovendo: Boolean, val chuvaAgora: Boolean, val codigo: Int, val eDia: Boolean,
              val umidade: Int, val chuvaHoje: Int)

    fun now(ctx: Context): Now? {
        val c = prefs(ctx)
        if (!c.contains("em")) return null
        return Now(c.getLong("em", 0), if (c.contains("temp")) c.getInt("temp", 0) else null, c.getBoolean("chovendo", false),
            c.getBoolean("chuva_agora", false), c.getInt("codigo", -1), c.getBoolean("eDia", true), c.getInt("umidade", -1), c.getInt("chuva", 0))
    }

    /** A previsão de amanhã gravada com a medida de agora ([em] = a mesma hora); [codigo] cru (WMO). */
    class Tomorrow(val max: Int, val min: Int, val codigo: Int, val chuva: Int, val em: Long)

    /** null = a fonte não deu o 2º dia ou a HOME nunca buscou. Quem lê: [TomorrowLine] (a ilha à noite). */
    fun tomorrow(ctx: Context): Tomorrow? {
        val c = prefs(ctx)
        if (!c.contains("amanha_max") || !c.contains("em")) return null
        return Tomorrow(c.getInt("amanha_max", 0), c.getInt("amanha_min", 0), c.getInt("amanha_codigo", -1),
            c.getInt("amanha_chuva", 0), c.getLong("em", 0))
    }

    /** Dia ou noite recalculado com o relógio (a HOME grava; o protetor e a previsão leem). */
    fun rememberDay(ctx: Context, eDia: Boolean) { prefs(ctx).edit().putBoolean("eDia", eDia).apply() }

    /** O que a HOME mostra na hora ao abrir, antes da rede. [linha] = null se está em outro idioma que [idioma]. */
    class Snapshot(val temp: Int, val max: Int, val min: Int, val codigo: Int, val chovendo: Boolean, val chuvaAgora: Boolean,
                   val eDia: Boolean, val lat: Double, val lon: Double, val linha: String?, val chance: Int)

    /** O clima guardado se tem até [maxIdadeMs], com linha e código; senão null. */
    fun recent(ctx: Context, idioma: String, maxIdadeMs: Long, agora: Long = System.currentTimeMillis()): Snapshot? {
        val c = prefs(ctx)
        if (!c.contains("linha") || ClockAge.of(c.getLong("em", 0), agora) > maxIdadeMs) return null
        val codigo = c.getInt("codigo", -1).takeIf { it >= 0 } ?: return null
        val temp = c.getInt("temp", 0)
        val (lat, lon) = place(ctx)
        val linha = if (c.getString("idioma", null) == idioma) c.getString("linha", "") else null
        return Snapshot(temp, c.getInt("max", temp), c.getInt("min", temp), codigo, c.getBoolean("chovendo", false),
            c.getBoolean("chuva_agora", false), c.getBoolean("eDia", true), lat, lon, linha, c.getInt("chance", -1))
    }
}
