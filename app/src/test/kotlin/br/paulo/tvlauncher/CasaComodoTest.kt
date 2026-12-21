package br.paulo.tvlauncher

import br.paulo.tvlauncher.network.CasaHA
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tela Casa por cômodo (13/11/2026): o template das áreas. Ler e agrupar estão no HomeAssistantRoomsTest (:core, G 10/12/2026). */
class CasaComodoTest {
    @Test fun templateSoDosDominiosDaTela() {
        val t = CasaHA.TEMPLATE_AREAS
        assertTrue(t.contains("area_name(s.entity_id)"))
        CasaHA.DOMINIOS.forEach { assertTrue(it, t.contains("'$it'")) }
    }
}
