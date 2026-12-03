package br.paulo.tvlauncher.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/** Alertas oficiais (OfficialAlerts.kt): resposta REAL do INMET de 02/12/2026 (sem os ícones), cidades e horas fixas. */
class OfficialAlertsTest {
    private val real = javaClass.getResourceAsStream("/weather/inmet-avisos-2026-12-02.json")!!.bufferedReader().readText()
    private val brasilia = ZoneId.of("America/Sao_Paulo")
    private fun ms(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) =
        LocalDateTime.of(y, mo, d, h, mi).atZone(brasilia).toInstant().toEpochMilli()

    private val sp = -23.55 to -46.63
    private val portoAlegre = -30.03 to -51.23
    private val lisboa = 38.7 to -9.14

    @Test fun respostaRealTemCincoAvisosSemRepetir() {
        val todos = InmetAlerts.parse(real)
        // 3 em "hoje" + 2 em "futuro", mas "Ventos Costeiros" aparece nos dois com o mesmo id_aviso.
        assertEquals(4, todos.size)
        assertEquals(todos.map { it.id }.toSet().size, todos.size)
        assertTrue(todos.all { it.source == "INMET" && it.risks.isNotEmpty() && it.instructions.isNotEmpty() })
    }

    @Test fun niveisPelaSeveridadeDoOrgao() {
        assertEquals(AlertLevel.MODERATE, InmetAlerts.nivel("Perigo Potencial"))
        assertEquals(AlertLevel.SEVERE, InmetAlerts.nivel("Perigo"))
        assertEquals(AlertLevel.EXTREME, InmetAlerts.nivel("Grande Perigo"))
        assertEquals(AlertLevel.MINOR, InmetAlerts.nivel("Perigo desconhecido".replace("Perigo", "Aviso")))
    }

    @Test fun saoPauloNoMeioDoDiaTemTempestadeGraveAntesDaPotencial() {
        val agora = ms(2026, 12, 2, 11)
        val ativos = OfficialAlerts.relevant(InmetAlerts.parse(real), sp.first, sp.second, agora)
        assertEquals(listOf("Tempestade", "Tempestade"), ativos.take(2).map { it.title })
        assertEquals(AlertLevel.SEVERE, ativos[0].level)        // "Perigo" (laranja) vem antes do amarelo
        assertEquals(AlertLevel.MODERATE, ativos[1].level)
        // "Chuvas Intensas" é de amanhã: fora da janela de 12 h às 11h (13 h antes), dentro às 20h.
        assertFalse(ativos.any { it.title == "Chuvas Intensas" })
        val noite = OfficialAlerts.relevant(InmetAlerts.parse(real), sp.first, sp.second, ms(2026, 12, 2, 20))
        assertTrue(noite.any { it.title == "Chuvas Intensas" })
    }

    @Test fun foraDaAreaNaoRecebeAviso() {
        val todos = InmetAlerts.parse(real)
        assertTrue(OfficialAlerts.relevant(todos, portoAlegre.first, portoAlegre.second, ms(2026, 12, 2, 15)).none { it.title == "Tempestade" })
        assertTrue(OfficialAlerts.relevant(todos, lisboa.first, lisboa.second, ms(2026, 12, 2, 15)).isEmpty())
    }

    @Test fun avisoQueJaAcabouSai() {
        val depois = ms(2026, 12, 3, 12)
        assertTrue(OfficialAlerts.relevant(InmetAlerts.parse(real), sp.first, sp.second, depois).none { it.title == "Tempestade" })
    }

    @Test fun horaEDeBrasiliaEODiaVemEmUtc() {
        val tempestade = InmetAlerts.parse(real).first { it.title == "Tempestade" && it.level == AlertLevel.SEVERE }
        assertEquals(ms(2026, 12, 2, 0), tempestade.startMs)
        assertEquals(ms(2026, 12, 2, 23, 59), tempestade.endMs)
    }

    @Test fun sequenciaMaisNovaSubstituiAVelha() {
        val poly = "{\\\"type\\\":\\\"Polygon\\\",\\\"coordinates\\\":[[[-47,-24],[-46,-24],[-46,-23],[-47,-23],[-47,-24]]]}"
        fun av(seq: Int, desc: String) = """{"id_aviso":7,"id_sequencia":$seq,"descricao":"$desc","severidade":"Perigo","data_inicio":"2026-12-02T00:00:00.000Z","hora_inicio":"00:00","data_fim":"2026-12-02T00:00:00.000Z","hora_fim":"23:59","poligono":"$poly","riscos":["r"],"instrucoes":["i"],"encerrado":false}"""
        val json = """{"hoje":[${av(2, "Nova")}],"futuro":[${av(1, "Velha")}]}"""
        val r = InmetAlerts.parse(json)
        assertEquals(1, r.size)
        assertEquals("Nova", r[0].title)
    }

    @Test fun avisoEncerradoOuQuebradoEPulado() {
        val poly = "{\\\"type\\\":\\\"Polygon\\\",\\\"coordinates\\\":[[[-47,-24],[-46,-24],[-46,-23],[-47,-23],[-47,-24]]]}"
        val ok = """{"id_aviso":1,"id_sequencia":1,"descricao":"Bom","severidade":"Perigo","data_inicio":"2026-12-02T00:00:00.000Z","hora_inicio":"00:00","data_fim":"2026-12-02T00:00:00.000Z","hora_fim":"23:59","poligono":"$poly","riscos":[],"instrucoes":[],"encerrado":false}"""
        val acabou = ok.replace("\"id_aviso\":1", "\"id_aviso\":2").replace("\"encerrado\":false", "\"encerrado\":true")
        val quebrado = """{"id_aviso":3,"descricao":"Sem datas","poligono":"$poly"}"""
        val r = InmetAlerts.parse("""{"hoje":[$ok,$acabou,$quebrado]}""")
        assertEquals(listOf("Bom"), r.map { it.title })
    }

    private val polyTeste = "{\\\"type\\\":\\\"Polygon\\\",\\\"coordinates\\\":[[[-47,-24],[-46,-24],[-46,-23],[-47,-23],[-47,-24]]]}"
    private fun versao(seq: Int, desc: String, encerrado: Boolean = false, poligono: String = polyTeste) =
        """{"id_aviso":7,"id_sequencia":$seq,"descricao":"$desc","severidade":"Perigo","data_inicio":"2026-12-02T00:00:00.000Z","hora_inicio":"00:00","data_fim":"2026-12-02T00:00:00.000Z","hora_fim":"23:59","poligono":"$poligono","riscos":["r"],"instrucoes":["i"],"encerrado":$encerrado}"""

    /** Caça r25: a versão nova encerrada era pulada antes de comparar a sequência, e a velha ainda aberta voltava. */
    @Test fun versaoNovaEncerradaTiraAVelhaAberta() {
        assertTrue(InmetAlerts.parse("""{"hoje":[${versao(2, "Nova", encerrado = true)}],"futuro":[${versao(1, "Velha")}]}""").isEmpty())
        assertTrue(InmetAlerts.parse("""{"hoje":[${versao(1, "Velha")}],"futuro":[${versao(2, "Nova", encerrado = true)}]}""").isEmpty())
        // Encerrada VELHA e versão nova aberta (o INMET reabriu): vale a nova.
        assertEquals(listOf("Nova"), InmetAlerts.parse("""{"hoje":[${versao(1, "Velha", encerrado = true)}],"futuro":[${versao(2, "Nova")}]}""").map { it.title })
    }

    /** Versão nova quebrada (sem polígono) não apaga a anterior válida do mesmo aviso: a anterior ainda protege. */
    @Test fun versaoNovaQuebradaNaoApagaAValida() {
        val r = InmetAlerts.parse("""{"hoje":[${versao(2, "Quebrada", poligono = "")}],"futuro":[${versao(1, "Velha")}]}""")
        assertEquals(listOf("Velha"), r.map { it.title })
    }

    @Test fun prazoDeAvisoQueSoComecaAmanha() {
        // Caça r25: "Chuvas Intensas" (28796) vai de 03/12 00:00 a 23:59; às 20h30 de 02/12 entra na janela de 12 h.
        val agora = ms(2026, 12, 2, 20, 30)
        val chuva = OfficialAlerts.relevant(InmetAlerts.parse(real), sp.first, sp.second, agora).first { it.title == "Chuvas Intensas" }
        val t = OfficialAlerts.timing(chuva, agora, brasilia)
        assertEquals(OfficialAlerts.Span.FROM_TO, t.span)   // diz quando começa, não só "até 23:59"
        assertEquals(OfficialAlerts.DayStyle.WEEKDAY, t.day)
    }

    @Test fun prazoQueAcabaNoutroDiaLevaODia() {
        val agora = ms(2026, 12, 2, 12)
        // 28797: 02/12 00:00 até 03/12 06:00. Ao meio-dia de 02/12, "até 06:00" parecia já ter acabado de manhã.
        val a = OfficialAlert("INMET", "28797", "X", AlertLevel.SEVERE, ms(2026, 12, 2, 0), ms(2026, 12, 3, 6), emptyList(), emptyList(), emptyList())
        val t = OfficialAlerts.timing(a, agora, brasilia)
        assertEquals(OfficialAlerts.Span.UNTIL, t.span)
        assertEquals(OfficialAlerts.DayStyle.WEEKDAY, t.day)
        // Começou e acaba hoje: só a hora, como antes.
        val hoje = OfficialAlerts.timing(InmetAlerts.parse(real).first { it.title == "Tempestade" && it.level == AlertLevel.SEVERE }, agora, brasilia)
        assertEquals(OfficialAlerts.Span.UNTIL, hoje.span)
        assertEquals(OfficialAlerts.DayStyle.NONE, hoje.day)
        // Mais de 6 dias: o dia da semana seria ambíguo, vai a data.
        val longe = OfficialAlert("INMET", "9", "X", AlertLevel.SEVERE, 0, ms(2026, 12, 12, 6), emptyList(), emptyList(), emptyList())
        assertEquals(OfficialAlerts.DayStyle.DATE, OfficialAlerts.timing(longe, agora, brasilia).day)
        // Começa mais tarde hoje e acaba hoje: começo e fim, só horas.
        val tarde = OfficialAlert("INMET", "8", "X", AlertLevel.SEVERE, ms(2026, 12, 2, 18), ms(2026, 12, 2, 23), emptyList(), emptyList(), emptyList())
        val tt = OfficialAlerts.timing(tarde, agora, brasilia)
        assertEquals(OfficialAlerts.Span.FROM_TO, tt.span)
        assertEquals(OfficialAlerts.DayStyle.NONE, tt.day)
    }

    @Test fun lixoNaRespostaNaoQuebra() {
        assertTrue(InmetAlerts.parse("").isEmpty())
        assertTrue(InmetAlerts.parse("<html>erro</html>").isEmpty())
        assertTrue(InmetAlerts.parse("{}").isEmpty())
        assertTrue(InmetAlerts.parse("""{"hoje":[null,1,"x"]}""").isEmpty())
    }

    @Test fun buracoNoPoligonoTiraOPonto() {
        val fora = listOf(doubleArrayOf(0.0, 0.0), doubleArrayOf(10.0, 0.0), doubleArrayOf(10.0, 10.0), doubleArrayOf(0.0, 10.0))
        val buraco = listOf(doubleArrayOf(4.0, 4.0), doubleArrayOf(6.0, 4.0), doubleArrayOf(6.0, 6.0), doubleArrayOf(4.0, 6.0))
        val p = AlertPolygon(fora, listOf(buraco))
        assertTrue(p.contains(2.0, 2.0))
        assertFalse(p.contains(5.0, 5.0))
        assertFalse(p.contains(20.0, 5.0))
    }

    @Test fun cartaoPegaOMaisGraveAindaNaoMostradoEIgnoraAvisoSimples() {
        val ativos = OfficialAlerts.relevant(InmetAlerts.parse(real), sp.first, sp.second, ms(2026, 12, 2, 20))
        val primeiro = OfficialAlerts.next(ativos, emptySet())!!
        assertEquals(AlertLevel.SEVERE, primeiro.level)
        val segundo = OfficialAlerts.next(ativos, setOf(OfficialAlerts.key(primeiro)))!!
        assertEquals(AlertLevel.MODERATE, segundo.level)
        val todos = ativos.map { OfficialAlerts.key(it) }.toSet()
        assertEquals(null, OfficialAlerts.next(ativos, todos))
        val simples = OfficialAlert("X", "1", "Aviso", AlertLevel.MINOR, 0, Long.MAX_VALUE, emptyList(), emptyList(), emptyList())
        assertEquals(null, OfficialAlerts.next(listOf(simples), emptySet()))
    }

    @Test fun caixaDoBrasil() {
        assertTrue(OfficialAlerts.inBrazil(sp.first, sp.second))
        assertTrue(OfficialAlerts.inBrazil(-3.1, -60.0))
        assertFalse(OfficialAlerts.inBrazil(lisboa.first, lisboa.second))
        assertFalse(OfficialAlerts.inBrazil(40.7, -74.0))
    }
}
