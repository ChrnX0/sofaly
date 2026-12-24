package br.paulo.tvlauncher

import org.junit.Assert.assertEquals
import org.junit.Test

/** O aviso fica o tempo pedido, e nunca menos do que leva para ler. */
class NoticeTimeTest {
    @Test fun oCurtoFicaOTempoPedido() {
        assertEquals(5, NoticeTime.seconds(5, "Despertador", "salvo"))
        assertEquals(300, NoticeTime.seconds(300, "Recado", "a".repeat(200)))
    }

    @Test fun oCompridoGanhaOTempoDeLer() {
        assertEquals(2 + 10, NoticeTime.seconds(4, "", "a".repeat(150)))
        assertEquals("arredonda para cima", 2 + 11, NoticeTime.seconds(4, "a", "a".repeat(150)))
    }

    @Test fun ideogramaPesaDobrado() {
        assertEquals(NoticeTime.seconds(1, "", "a".repeat(120)), NoticeTime.seconds(1, "", "録".repeat(60)))
        assertEquals(NoticeTime.seconds(1, "", "a".repeat(120)), NoticeTime.seconds(1, "", "한".repeat(60)))
    }
}
