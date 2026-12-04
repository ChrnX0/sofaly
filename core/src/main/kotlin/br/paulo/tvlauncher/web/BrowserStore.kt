package br.paulo.tvlauncher.web

import android.content.Context

/**
 * O que o navegador guarda por perfil: tamanho da letra por site, favoritos e histórico (refatoração G, 04/12/2026:
 * saiu da BrowserActivity sem mudar nada). Cada um no seu arquivo de preferências, chave = prefixo + a chave de dados do
 * perfil ([profileKey], "" = compartilhado). [ctx] é o da tela: no :browser ela embrulha as preferências entre processos.
 */
class BrowserStore(private val ctx: Context, private val profileKey: () -> String) {
    private fun zoomPrefs() = ctx.getSharedPreferences("browser_zoom", Context.MODE_PRIVATE)
    private fun favPrefs() = ctx.getSharedPreferences("browser_favs", Context.MODE_PRIVATE)
    private fun histPrefs() = ctx.getSharedPreferences("browser_hist", Context.MODE_PRIVATE)
    private fun zoomKey() = "zoom:" + profileKey()
    private fun favKey() = "favs:" + profileKey()
    private fun histKey() = "hist:" + profileKey()

    private fun savedZoom(): Map<String, Int> = BrowserZoom.parse(zoomPrefs().getString(zoomKey(), ""))

    /** O tamanho da letra lembrado para o site de [url] ([BrowserZoom.para]). */
    fun zoomFor(url: String): Int = BrowserZoom.para(savedZoom(), url)

    fun saveZoom(url: String, value: Int) {
        zoomPrefs().edit().putString(zoomKey(), BrowserZoom.toJson(BrowserZoom.guardar(savedZoom(), url, value))).apply()
    }

    fun favorites(): List<BrowserFavorites.Fav> = BrowserFavorites.parse(favPrefs().getString(favKey(), ""))

    fun saveFavorites(l: List<BrowserFavorites.Fav>) { favPrefs().edit().putString(favKey(), BrowserFavorites.toJson(l)).apply() }

    fun history(): List<BrowserHistory.Item> = BrowserHistory.parse(histPrefs().getString(histKey(), ""))

    /** A página entra no histórico do perfil ([BrowserHistory.add]); a página em branco não. */
    fun addToHistory(url: String, title: String) {
        if (url == "about:blank") return
        histPrefs().edit().putString(histKey(), BrowserHistory.toJson(BrowserHistory.add(history(), url, title))).apply()
    }

    fun clearHistory() { histPrefs().edit().remove(histKey()).apply() }
}
