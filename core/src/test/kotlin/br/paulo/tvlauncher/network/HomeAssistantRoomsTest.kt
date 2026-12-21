package br.paulo.tvlauncher.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Tela Casa por cômodo (13/11/2026): ler as áreas do Home Assistant e agrupar os cartões. Era o CasaComodoTest (G, 10/12/2026). */
class HomeAssistantRoomsTest {
    @Test fun lerAreasDoTemplate() {
        val m = HomeAssistantRooms.readAreas("""[["light.luz_1","Quarto"],["light.luz_2",null],["switch.cafe","  Cozinha "],["x","Sala"]]""")!!
        assertEquals(mapOf("light.luz_1" to "Quarto", "switch.cafe" to "Cozinha"), m)   // sem área e id inválido ficam de fora
        assertEquals(emptyMap<String, String>(), HomeAssistantRooms.readAreas("[]"))
    }

    @Test fun lerAreasEmbrulhadaOuQuebrada() {
        assertEquals(mapOf("light.a" to "Sala"), HomeAssistantRooms.readAreas("\"[[\\\"light.a\\\",\\\"Sala\\\"]]\""))
        assertNull(HomeAssistantRooms.readAreas("Error rendering template"))
    }

    @Test fun agrupaPorComodoEmOrdemComSemComodoNoFim() {
        val lista = listOf("scene.noite", "light.luz_1", "switch.tv", "light.abajur", "script.bom_dia")
        val areas = mapOf("light.luz_1" to "Quarto", "scene.noite" to "Quarto", "switch.tv" to "Área externa",
            "light.abajur" to "quarto de hóspedes")
        val g = HomeAssistantRooms.group(lista, areas) { it }
        // "Área" antes de "Quarto" (acento e maiúscula não mudam a ordem); sem cômodo (null) por último
        assertEquals(listOf("Área externa", "Quarto", "quarto de hóspedes", null), g.map { it.first })
        // dentro do cômodo: aparelhos antes das cenas
        assertEquals(listOf("light.luz_1", "scene.noite"), g[1].second)
        assertEquals(listOf("script.bom_dia"), g[3].second)
    }

    @Test fun semAreasTudoSemComodo() {
        val g = HomeAssistantRooms.group(listOf("light.a"), emptyMap()) { it }
        assertEquals(1, g.size)
        assertNull(g[0].first)
    }
}
