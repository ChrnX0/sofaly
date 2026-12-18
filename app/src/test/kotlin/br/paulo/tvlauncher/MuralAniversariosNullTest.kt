package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.Aniversarios
import br.paulo.tvlauncher.family.Mural
import org.junit.Assert.assertEquals
import org.junit.Test

class MuralAniversariosNullTest {
    @Test fun muralDeJsonIgnoraItensNull() {
        val c = Mural.deJson("""{"compras":["leite",null],"recados":[null,"Dentista"],"lidos":[null]}""")
        assertEquals(listOf("leite"), c.compras)
        assertEquals(listOf("Dentista"), c.recados)
        assertEquals(emptyList<String>(), c.lidos)
    }

    @Test fun aniversariosDeJsonIgnoraNomeNull() {
        val l = Aniversarios.deJson("""[{"nome":null,"dia":10,"mes":5},{"nome":"Ana","dia":12,"mes":6,"ano":null}]""")
        assertEquals(listOf(Aniversarios.Pessoa("Ana", 12, 6, null)), l)
    }
}
