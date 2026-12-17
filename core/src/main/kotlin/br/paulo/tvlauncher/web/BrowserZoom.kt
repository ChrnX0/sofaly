package br.paulo.tvlauncher.web

import org.json.JSONObject

/**
 * Tamanho da letra do navegador, por site e por perfil (02/12/2026).
 *
 * Porquê: a letra fixa em 125% serve a uns e não a quem vê a TV de longe; o site de notícias pede 175%, o de
 * vídeo já vem grande. Para quê: "Tamanho da letra" no menu Mais muda a página aberta na hora e o site lembra a
 * escolha na próxima visita, para o perfil de quem escolheu. Como: passos fixos (100 a 250%), um valor por
 * endereço do site (sem "www."), texto em JSON nas preferências "browser_zoom" com a chave "zoom:" + Perfil.chaveDados
 * (a mesma lógica dos favoritos, [BrowserFavorites]); sem escolha salva vale a regra de [BrowserRules.textZoomFor]. Lógica pura.
 */
object BrowserZoom {
    val STEPS = listOf(100, 125, 150, 175, 200, 250)
    const val MAX_SITES = 200

    /** Site da página sem "www." e em minúsculas; vazio se o endereço não for http/https. */
    fun site(url: String): String {
        if (!BrowserRules.allowed(url)) return ""
        val depois = url.trim().substringAfter("://")
        val fim = depois.indexOfFirst { it == '/' || it == '\\' || it == '?' || it == '#' }
        val autoridade = if (fim < 0) depois else depois.substring(0, fim)
        return autoridade.substringAfterLast('@').substringBefore(':').lowercase().removePrefix("www.")
    }

    /** O passo vizinho de [atual] (que pode ser qualquer número: vai para o passo mais próximo antes); nas pontas fica onde está. */
    fun passo(atual: Int, maior: Boolean): Int {
        val i = STEPS.indices.minByOrNull { Math.abs(STEPS[it] - atual) } ?: 0
        return STEPS[(i + if (maior) 1 else -1).coerceIn(0, STEPS.size - 1)]
    }

    /** O valor salvo para o site da página, ou a regra de sempre quando não há. */
    fun para(salvos: Map<String, Int>, url: String): Int =
        salvos[site(url)]?.takeIf { it in STEPS } ?: BrowserRules.textZoomFor(url)

    /** Guarda a escolha do site; escolher o valor da regra de sempre apaga a linha (a lista não enche à toa). */
    fun guardar(salvos: Map<String, Int>, url: String, valor: Int): Map<String, Int> {
        val s = site(url)
        if (s.isEmpty() || valor !in STEPS) return salvos
        val novo = LinkedHashMap(salvos)
        novo.remove(s)
        if (valor != BrowserRules.textZoomFor(url)) novo[s] = valor
        while (novo.size > MAX_SITES) novo.remove(novo.keys.first())   // sai o mais antigo
        return novo
    }

    fun toJson(m: Map<String, Int>): String = JSONObject().also { o -> m.forEach { (k, v) -> o.put(k, v) } }.toString()

    /** Texto estragado ou vazio vira mapa vazio; valor fora dos passos é descartado. */
    fun parse(json: String?): Map<String, Int> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(json)
            val m = LinkedHashMap<String, Int>()
            val it = o.keys()
            while (it.hasNext() && m.size < MAX_SITES) {
                val k = it.next()
                val v = o.optInt(k, -1)
                if (k.isNotEmpty() && v in STEPS) m[k] = v
            }
            m.toMap()
        }.getOrDefault(emptyMap())
    }
}
