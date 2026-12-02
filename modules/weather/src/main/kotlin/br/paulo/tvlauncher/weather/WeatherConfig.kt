package br.paulo.tvlauncher.weather

import br.paulo.tvlauncher.BuildConfig

/**
 * Os ajustes do clima que moravam no Config.kt do app (o Config continua com os mesmos nomes, apontando para cá).
 * Os dados pessoais (coordenadas, unidade, estação, eclipses da cidade) vêm do pessoal.properties pelo BuildConfig.
 */
object WeatherConfig {
    // Coordenadas de reserva: a localização de verdade vem da própria TV (Wi-Fi do Android, depois IP; Localizacao.kt).
    // Caça de 02/12/2026 (ângulo primeira instalação): o build publicado não tem pessoal.properties, então a reserva era
    // 0°/0° (golfo da Guiné). Numa TV nova sem internet o céu escuro e o fundo "Com o tempo" seguiam o sol de lá: às 16h
    // no Brasil já era noite. Ordem agora: o último ponto do clima (prefs "clima"), a do pessoal.properties, a maior
    // cidade do fuso da TV (lida em segundo plano, sem guardar a lista), e só então 0/0.
    val LATITUDE: Double get() = reserva().first
    val LONGITUDE: Double get() = reserva().second
    val USAR_FAHRENHEIT: Boolean = BuildConfig.USAR_FAHRENHEIT
    // Estação de medição (aeroporto, código ICAO) fixa; vazio = a mais perto, escolhida sozinha.
    val ESTACAO_METAR: String = BuildConfig.ESTACAO_METAR
    // Minutos depois do PÔR do sol real (Astronomia.nascerEPor) em que o ícone ainda considera "dia". A Open-Meteo marca
    // noite no instante exato do pôr, sem o crepúsculo civil. Flagrado em 03/11/2026 às 18:38: pôr às 18:24, ícone já de
    // lua, mas a foto da varanda mostrava céu claramente ainda claro.
    const val MARGEM_CREPUSCULO_MIN = 20

    // Eclipses solares visíveis da cidade (chave eclipses do pessoal.properties; formato em pessoal.properties.exemplo).
    // Cada um: 1º contato, máximo, último contato (UTC, ISO-8601) e a magnitude. Sem a chave, nunca aparece eclipse.
    val ECLIPSES_SOLARES: List<EclipseSolar> = eclipsesDe(BuildConfig.ECLIPSES)

    /** "ini,max,fim,mag; ini,max,fim,mag" -> lista. Um item malformado é ignorado (não derruba o launcher). */
    fun eclipsesDe(texto: String): List<EclipseSolar> = texto.split(';').mapNotNull { item ->
        val c = item.split(',').map { it.trim() }
        if (c.size != 4) return@mapNotNull null
        try { EclipseSolar(c[0], c[1], c[2], c[3].toDouble()) } catch (e: Exception) { null }
    }

    private val doBuild = BuildConfig.LATITUDE to BuildConfig.LONGITUDE
    @Volatile private var doFuso: Pair<Double, Double>? = null
    private val buscandoFuso = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun reserva(): Pair<Double, Double> {
        val ctx = try { br.paulo.tvlauncher.AppContext.app } catch (e: Exception) { return doBuild }   // testes JVM, antes do onCreate
        val c = ctx.getSharedPreferences(br.paulo.tvlauncher.Prefs.CLIMA, android.content.Context.MODE_PRIVATE)
        if (c.contains("lat") && c.contains("lon")) {
            val lat = c.getFloat("lat", 0f).toDouble(); val lon = c.getFloat("lon", 0f).toDouble()
            if (LocalClima.coordenadaValida(lat, lon)) return lat to lon
        }
        return escolher(doBuild, doFuso) { buscarFuso(ctx) }
    }

    /** Puro (WeatherConfigTest): a do build se existe; senão a do fuso já achada; senão pede a busca e fica com 0/0. */
    fun escolher(doBuild: Pair<Double, Double>, doFuso: Pair<Double, Double>?, buscar: () -> Unit): Pair<Double, Double> {
        if (doBuild.first != 0.0 || doBuild.second != 0.0) return doBuild
        if (doFuso != null) return doFuso
        buscar()
        return doBuild
    }

    private fun buscarFuso(ctx: android.content.Context) {
        if (!buscandoFuso.compareAndSet(false, true)) return
        br.paulo.tvlauncher.Fundo.rodar("clima-fuso") {
            CidadesOffline.doFusoSemGuardar(ctx, java.util.TimeZone.getDefault().id)?.let { doFuso = it.lat to it.lon }
        }
    }
}
