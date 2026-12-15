package br.paulo.tvlauncher

import br.paulo.tvlauncher.alarm.Lembretes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lembretes por push: o plano que a TV monta e as regras de envio (puro, sem rede nem cifra). */
class LembretesPushTest {
    private val agora = 1_800_000_000_000L
    private val h = 3_600_000L

    private fun l(canal: String, inicio: Long, avisado: Boolean = false, trocar: Boolean = false, palavra: String = "") =
        Lembretes.Lembrete(canal, "Canal $canal", "Jogo", inicio, inicio + h, palavra, avisado, trocar)

    private fun item(l: Lembretes.Lembrete) = LembretesPush.Item(LembretesPush.idDe(l.chave), l.momento, "vapid t=a,k=b", "AAAA")

    @Test fun idCabeNoQueOServidorAceita() {
        val ok = Regex("^[A-Za-z0-9_-]{1,40}$")
        assertTrue(ok.matches(LembretesPush.idDe("canal 1|1800000000000")))
        assertEquals(LembretesPush.idDe("a|1"), LembretesPush.idDe("a|1"))
        assertFalse(LembretesPush.idDe("a|1") == LembretesPush.idDe("a|2"))
    }

    @Test fun planoSoTemOQueValeMandar() {
        val ok = l("1", agora + 3 * h)
        val jaAvisado = l("2", agora + 3 * h, avisado = true)
        val trocaSozinho = l("3", agora + 3 * h, trocar = true)
        val longe = l("4", agora + 30 * h)
        val passou = l("5", agora - h)
        val plano = LembretesPush.montar(listOf(longe, passou, trocaSozinho, jaAvisado, ok), agora) { item(it) }
        assertEquals(listOf(LembretesPush.idDe(ok.chave)), plano.map { it.id })
    }

    @Test fun maisCedoPrimeiroELimiteDe20() {
        val muitos = (1..30).map { l("c$it", agora + (31 - it) * 30 * 60_000L) }
        val plano = LembretesPush.montar(muitos, agora) { item(it) }
        assertEquals(LembretesPush.MAX_ITENS, plano.size)
        assertEquals(plano.map { it.at }.sorted(), plano.map { it.at })
        assertTrue(plano.last().at < muitos.maxOf { it.momento })
    }

    @Test fun blocoGrandeDemaisFicaDeFora() {
        val a = l("1", agora + 3 * h)
        val plano = LembretesPush.montar(listOf(a), agora) { item(it).copy(body = "A".repeat(LembretesPush.MAX_BLOCO_B64 + 1)) }
        assertTrue(plano.isEmpty())
    }

    @Test fun corpoDoPut() {
        val a = l("1", agora + 3 * h)
        val j = org.json.JSONObject(LembretesPush.corpo("https://fcm.googleapis.com/x", listOf(item(a))))
        assertEquals(1, j.getInt("v"))
        assertEquals("https://fcm.googleapis.com/x", j.getString("endpoint"))
        assertEquals(1, j.getJSONArray("items").length())
        assertEquals(a.momento, j.getJSONArray("items").getJSONObject(0).getLong("at"))
    }

    @Test fun codigosViramResultados() {
        assertEquals(LembretesPush.Res.OK, LembretesPush.resultadoDe(200))
        assertEquals(LembretesPush.Res.LIMITE_DO_DIA, LembretesPush.resultadoDe(429))
        assertEquals(LembretesPush.Res.INDISPONIVEL, LembretesPush.resultadoDe(503))
        assertEquals(LembretesPush.Res.RECUSADO, LembretesPush.resultadoDe(401))
    }

    @Test fun quandoReenviar() {
        assertTrue(LembretesPush.precisaEnviar("b", "a", agora, agora, 0))            // plano mudou
        assertFalse(LembretesPush.precisaEnviar("a", "a", agora - h, agora, 0))       // igual e recente
        assertTrue(LembretesPush.precisaEnviar("a", "a", agora - 21 * h, agora, 0))   // igual mas velho (renova)
        assertFalse(LembretesPush.precisaEnviar("b", "a", agora, agora, LembretesPush.MAX_ENVIOS_DIA)) // teto do dia
        assertTrue(LembretesPush.precisaEnviar("x", null, 0, agora, 0))               // primeiro envio
    }

    @Test fun hashDependeDoPlano() {
        val a = item(l("1", agora + 3 * h)); val b = item(l("2", agora + 4 * h))
        assertEquals(LembretesPush.hashDe(listOf(a, b)), LembretesPush.hashDe(listOf(a, b)))
        assertFalse(LembretesPush.hashDe(listOf(a)) == LembretesPush.hashDe(listOf(a, b)))
    }

    @Test fun apagarContaNoDiaEFalhaMantemOPlano() {
        val hoje = agora / 86_400_000L
        val antes = LembretesPush.Estado("h", agora - h, setOf("a|1"), hoje, 9)
        val ok = LembretesPush.aposApagar(antes, LembretesPush.Res.OK, hoje, agora)!!
        assertEquals(10, ok.envios)                 // o DELETE conta; antes zerava e dava para passar do teto do servidor
        assertTrue(ok.chaves.isEmpty())             // nada mais coberto: a TV volta a avisar sozinha
        assertFalse(LembretesPush.precisaEnviar("x", ok.hash, ok.em, agora, ok.envios))  // 10 gravações: sem mais envios hoje
        for (falha in listOf(LembretesPush.Res.SEM_REDE, LembretesPush.Res.INDISPONIVEL, LembretesPush.Res.LIMITE_DO_DIA, LembretesPush.Res.RECUSADO))
            assertTrue(LembretesPush.aposApagar(antes, falha, hoje, agora) === antes)   // servidor ainda avisa: não dobrar
        assertEquals(1, LembretesPush.aposApagar(null, LembretesPush.Res.OK, hoje, agora)!!.envios)
        assertEquals(0, LembretesPush.enviosDe(antes, hoje + 1))   // virou o dia: zera
    }
}
