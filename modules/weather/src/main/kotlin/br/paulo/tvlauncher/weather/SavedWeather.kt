package br.paulo.tvlauncher.weather

import android.content.Context
import br.paulo.tvlauncher.Prefs

/**
 * O clima que a HOME guarda a cada busca (refatoração G, HOME passo 3, 02/12/2026: saiu da MainActivity sem mudar
 * nada). A previsão aberta por voz ("Boletim do Tempo"), o protetor de tela, o descanso, o fundo "Com o tempo", o
 * painel e o MCP não buscam: leem estas chaves das prefs "clima" ([Prefs.CLIMA]; o que é cache e o que é escolha da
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
            .apply { r.amanha?.let { (aMax, aMin, aCod, aChuva) ->   // previsão de amanhã: a barra do protetor
                putInt("amanha_max", aMax).putInt("amanha_min", aMin).putInt("amanha_codigo", aCod).putInt("amanha_chuva", aChuva) } }
            .putFloat("lat", r.ponto.lat.toFloat()).putFloat("lon", r.ponto.lon.toFloat())
            .putString("linha", r.linha)
            .putInt("chance", if (r.chovendo) -1 else r.picoChuva)   // a chance curta da linha (mostrarChance)
            .putString("horas", r.horas)   // próximas horas: o céu da noite confere se estará limpo
            .putString("idioma", idioma)
            .putLong("em", agora).apply()
    }
}
