package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.optText
import org.json.JSONArray
import org.json.JSONObject

/**
 * Brilho, cor e temperatura da luz na Casa (Home Assistant), lógica pura. Refatoração G (10/12/2026): era o
 * CasaHA.CorLuz/coresDisponiveis/proximaCor/corpoCor/regulavel/brilhoPct/proximoBrilho (no :ui); desceu para o :core
 * com o mesmo comportamento. O CasaHA monta as entidades e manda os pedidos; a tela Casa usa daqui os tons e os passos.
 */
object HomeAssistantLight {
    /**
     * Os tons que a tela Casa oferece com ▲ ▼ no ajuste da luz. Temperatura em kelvin (luz branca: quente, neutra,
     * fria) ou matiz/saturação (luz colorida). Lista curta de propósito: no controle, escolher entre 10 é rápido; uma
     * roda de cores não seria.
     */
    enum class Tone(val kelvin: Int? = null, val hue: Int = 0, val saturation: Int = 0) {
        QUENTE(kelvin = 2700), NEUTRA(kelvin = 4000), FRIA(kelvin = 6500),
        VERMELHO(hue = 0, saturation = 100), LARANJA(hue = 25, saturation = 100), AMARELO(hue = 50, saturation = 100),
        VERDE(hue = 120, saturation = 100), AZUL(hue = 230, saturation = 100), ROXO(hue = 275, saturation = 100),
        ROSA(hue = 320, saturation = 60);
        val isTemperature get() = kelvin != null
    }

    /**
     * Luz com brilho: o Home Assistant lista os modos de cor; só "onoff" (ou nada) = só liga e desliga.
     * Luz apagada não manda "brightness", por isso a decisão vem dos modos e não do brilho.
     */
    fun isDimmable(id: String, attributes: JSONObject?): Boolean {
        if (!id.startsWith("light.") || attributes == null) return false
        val modes = attributes.optJSONArray("supported_color_modes") ?: return attributes.has("brightness")
        return (0 until modes.length()).any { modes.optText(it) != "onoff" }
    }

    /** "brightness" do Home Assistant (0-255) em porcentagem, 1-100; null quando não vem (luz apagada). */
    fun brightnessPct(attributes: JSONObject?): Int? {
        if (attributes == null || !attributes.has("brightness") || attributes.isNull("brightness")) return null
        val b = attributes.optDouble("brightness", Double.NaN)
        if (b.isNaN()) return null
        return Math.round(b * 100 / 255).toInt().coerceIn(1, 100)
    }

    /** Próximo brilho com ◀ ▶ na tela Casa: passos de 10 %, de 0 (apagada) a 100. */
    fun nextBrightness(current: Int?, step: Int): Int {
        val a = current ?: 0
        val target = if (step > 0) (a / 10 + 1) * 10 else ((a + 9) / 10 - 1) * 10
        return target.coerceIn(0, 100)
    }

    /**
     * Pelos modos de cor que o Home Assistant lista (`supported_color_modes`): "color_temp" = só as 3 temperaturas;
     * "hs", "xy", "rgb", "rgbw" ou "rgbww" = as temperaturas e as cores (o Home Assistant converte a temperatura em
     * cor para quem não tem branco ajustável). "brightness", "onoff" ou nada = nenhum tom.
     */
    fun tones(id: String, attributes: JSONObject?): List<Tone> {
        if (!id.startsWith("light.") || attributes == null) return emptyList()
        val a = attributes.optJSONArray("supported_color_modes") ?: return emptyList()
        val modes = (0 until a.length()).map { a.optText(it) }.toSet()
        val color = modes.any { it in setOf("hs", "xy", "rgb", "rgbw", "rgbww") }
        return when {
            color -> Tone.values().toList()
            "color_temp" in modes -> Tone.values().filter { it.isTemperature }
            else -> emptyList()
        }
    }

    /** Próximo tom com ▲ ▼ (dá a volta). [current] -1 = nenhum escolhido ainda: ▼ vai ao 1º, ▲ ao último. */
    fun nextTone(count: Int, current: Int, step: Int): Int {
        if (count <= 0) return -1
        if (current !in 0 until count) return if (step > 0) 0 else count - 1
        return Math.floorMod(current + step, count)
    }

    /** Corpo do light.turn_on para o tom (acende a luz junto). */
    fun toneBody(id: String, t: Tone): JSONObject = JSONObject().put("entity_id", id).apply {
        if (t.kelvin != null) put("color_temp_kelvin", t.kelvin)
        else put("hs_color", JSONArray().put(t.hue).put(t.saturation))
    }
}
