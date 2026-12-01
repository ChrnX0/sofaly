package br.paulo.tvlauncher.weather

import android.util.Log
import java.net.HttpURLConnection
import java.net.URL

/**
 * Um pedido de previsão ao NOSSO servidor (api.sofaly.tv), com guarda curta e pausa (enxugamento da G, 01/12/2026).
 *
 * Por quê: [WeatherApiSource] e [OpenModelsSource] tinham a mesma busca copiada linha a linha (guarda de 15 min por
 * ponto, assinatura da cota por TV, pausa longa no 503 e curta em qualquer outra falha); uma correção numa não chegava
 * na outra. Cada fonte tem a SUA instância (pausa e guarda separadas), só a receita é uma.
 */
class SofalyWeatherCall(private val urlBase: String, private val tag: String) {
    companion object {
        /** 503 = servidor sem a fonte configurada (só muda com um deploy): não pergunta de novo por 6 h. */
        const val PAUSA_MS = 6 * 3_600_000L
        /** Falha passageira (sem rede, 502, 429 do limite do servidor): tenta de novo em 15 min. */
        const val PAUSA_CURTA_MS = 15 * 60_000L
        /** O servidor guarda 30 min; aqui 15 min basta para a HOME, a Previsão e os avisos dividirem uma chamada. */
        const val GUARDA_MS = 15 * 60_000L

        /** 503 = pausa longa. Qualquer outra coisa é passageira. Puro (testado). */
        fun pausaPara(status: Int): Long = if (status == 503) PAUSA_MS else PAUSA_CURTA_MS
    }

    @Volatile private var pausaAte = 0L
    private class Guardado(val chave: String, val corpo: String, val em: Long)
    @Volatile private var guardado: Guardado? = null

    fun emPausa(agora: Long = System.currentTimeMillis()) = agora < pausaAte

    /** Só para o teste de telas (ver [ClimaMet.esquecerCache]). */
    fun esquecerCache() { guardado = null }

    /** O corpo da resposta (200) para o ponto, ou null (em pausa, falha). Fora da thread da tela. */
    @Synchronized
    fun buscar(lat: Double, lon: Double): String? {
        if (emPausa()) return null
        val chave = ClimaMet.coord(lat) + "," + ClimaMet.coord(lon)
        val agora = System.currentTimeMillis()
        guardado?.takeIf { it.chave == chave && agora - it.em < GUARDA_MS }?.let { return it.corpo }
        val c = URL("$urlBase?lat=${ClimaMet.coord(lat)}&lon=${ClimaMet.coord(lon)}").openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000; c.readTimeout = 8000
            c.setRequestProperty("User-Agent", ClimaMet.AGENTE)
            br.paulo.tvlauncher.RelaySign.sign(c)   // cota do dia por TV (item 23)
            if (c.responseCode == 200) {
                c.inputStream.bufferedReader().use { it.readText() }.also { guardado = Guardado(chave, it, agora) }
            } else {
                val pausa = pausaPara(c.responseCode)
                Log.i(tag, "servidor respondeu ${c.responseCode}: MET Norway por ${pausa / 60_000} min")
                pausaAte = agora + pausa
                null
            }
        } catch (e: Exception) {
            Log.w(tag, "falhou: ${e.javaClass.simpleName}")
            pausaAte = agora + PAUSA_CURTA_MS   // sem rede: tenta de novo logo
            null
        } finally { c.disconnect() }
    }
}
