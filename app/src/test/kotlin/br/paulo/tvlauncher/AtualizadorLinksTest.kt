package br.paulo.tvlauncher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** O mapa nome -> link da Release que o updater e as partes sob demanda leem (uma cópia só desde 01/12/2026). */
class AtualizadorLinksTest {
    @Test fun nomeParaLink() {
        val r = JSONObject("""{"assets":[
            {"name":"sofaly-launcher.apk","browser_download_url":"https://x/a.apk"},
            {"name":"sofaly-launcher.apk.sha256","browser_download_url":"https://x/a.sha256"}]}""")
        assertEquals(mapOf("sofaly-launcher.apk" to "https://x/a.apk", "sofaly-launcher.apk.sha256" to "https://x/a.sha256"),
            Atualizador.links(r))
    }

    @Test fun semAssetsMapaVazio() {
        assertEquals(emptyMap<String, String>(), Atualizador.links(JSONObject("""{"tag_name":"v1"}""")))
    }
}
