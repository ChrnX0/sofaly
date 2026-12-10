package br.paulo.tvlauncher

import br.paulo.tvlauncher.player.Programa
import br.paulo.tvlauncher.player.Xmltv
import java.io.ByteArrayInputStream
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.kxml2.io.KXmlParser

/**
 * Testes de propriedade do XMLTV (caça de EPG): em vez de exemplos, sorteia centenas de guias com semente fixa e confere
 * o que TEM que valer: a data lida volta ao instante certo em qualquer fuso/formato, só entra programa da janela e dos
 * canais pedidos, saída ordenada, título com entidades volta inteiro, e programa sem "stop" termina no próximo.
 */
class XmltvPropriedadesTest {
    private val SEMENTE = 20261210L
    private val min = 60_000L
    private val h = 60 * min

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun ler(xml: String, canais: Set<String> = emptySet(), desde: Long = Long.MIN_VALUE, ate: Long = Long.MAX_VALUE) =
        Xmltv.ler(KXmlParser(), ByteArrayInputStream(xml.toByteArray()), canais, desde, ate)

    @Test
    fun dataVoltaAoInstanteEmQualquerFusoEFormato() {
        val rnd = Random(SEMENTE)
        repeat(2000) { n ->
            val instante = Instant.ofEpochSecond(rnd.nextLong(0L, 4_100_000_000L))   // 1970..2099, com segundos
            val offMin = (rnd.nextInt(-14 * 4, 14 * 4 + 1)) * 15
            val off = ZoneOffset.ofTotalSeconds(offMin * 60)
            val local = instante.atOffset(off)
            val corpo = local.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
            val sinal = if (offMin < 0) "-" else "+"
            val a = Math.abs(offMin)
            val hhmm = "%02d%02d".format(a / 60, a % 60)
            val texto = when (n % 4) {
                0 -> "$corpo $sinal$hhmm"
                1 -> "$corpo$sinal$hhmm"
                2 -> "$corpo $sinal${hhmm.substring(0, 2)}:${hhmm.substring(2)}"
                else -> "  $corpo $sinal$hhmm  "
            }
            assertEquals("texto='$texto'", instante.toEpochMilli(), Xmltv.data(texto))
        }
    }

    @Test
    fun dataSemSegundosEhIgualACom00() {
        val rnd = Random(SEMENTE + 1)
        repeat(500) {
            val i = Instant.ofEpochSecond(rnd.nextLong(0L, 4_000_000_000L) / 60 * 60)
            val l = i.atOffset(ZoneOffset.UTC)
            val com = l.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + " +0000"
            val sem = l.format(DateTimeFormatter.ofPattern("yyyyMMddHHmm")) + " +0000"
            assertEquals(Xmltv.data(com), Xmltv.data(sem))
            assertEquals(i.toEpochMilli(), Xmltv.data(sem))
        }
    }

    private class Prog(val canal: String, val ini: Long, val fim: Long?, val titulo: String)

    private fun fmt(ms: Long) = Instant.ofEpochMilli(ms).atOffset(ZoneOffset.UTC)
        .format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + " +0000"

    private val pedacos = listOf("Tom & Jerry", "<b>", "Ação", "\"x\"", "A'B", "日本", "  ", "&amp;", "Jornal", "CSI: Miami", "😀", "é")
    private fun titulo(rnd: Random): String {
        val t = (0..rnd.nextInt(1, 4)).joinToString(" ") { pedacos[rnd.nextInt(pedacos.size)] }.trim()
        return t.ifEmpty { "T" }
    }

    @Test
    fun guiaAleatorioRespeitaJanelaCanaisOrdemETitulo() {
        val base = 1_800_000_000_000L
        repeat(150) { rodada ->
            val rnd = Random(SEMENTE * 31 + rodada)
            val canais = (1..rnd.nextInt(1, 6)).map { "c$it.br" }
            val progs = ArrayList<Prog>()
            for (c in canais) {
                var t = base + rnd.nextLong(0, 5) * h
                repeat(rnd.nextInt(0, 12)) {
                    val dur = rnd.nextLong(1, 4 * 60) * min
                    progs += Prog(c, t, t + dur, titulo(rnd))
                    t += dur + rnd.nextLong(0, 30) * min
                }
            }
            val xml = buildString {
                append("<?xml version=\"1.0\" encoding=\"UTF-8\"?><tv>")
                progs.shuffled(rnd).forEach {
                    append("<programme channel=\"${it.canal}\" start=\"${fmt(it.ini)}\" stop=\"${fmt(it.fim!!)}\"><title>${esc(it.titulo)}</title></programme>")
                }
                append("</tv>")
            }
            val pedidos = canais.filter { rnd.nextBoolean() }.toSet()
            val desde = base + rnd.nextLong(0, 10) * h
            val ate = desde + rnd.nextLong(1, 12) * h
            val lidos = ler(xml, pedidos, desde, ate)

            val esperados = progs.filter { (pedidos.isEmpty() || it.canal in pedidos) && it.fim!! > desde && it.ini < ate }
            val msg = "rodada=$rodada"
            assertEquals(msg, esperados.size, lidos.size)
            // ordem: canal, depois início
            assertEquals(msg, lidos.sortedWith(compareBy({ it.guiaId }, { it.inicio })), lidos)
            // conteúdo: cada esperado aparece com o mesmo título, início e fim
            val chaveLida = lidos.map { Triple(it.guiaId, it.inicio, it.titulo to it.fim) }.toSet()
            esperados.forEach { assertTrue("$msg falta ${it.canal} ${it.titulo}", Triple(it.canal, it.ini, it.titulo to it.fim!!) in chaveLida) }
            lidos.forEach { assertTrue(msg, it.fim > it.inicio) }
        }
    }

    @Test
    fun semStopTerminaNoProximoDoMesmoCanal() {
        val base = 1_800_000_000_000L
        repeat(150) { rodada ->
            val rnd = Random(SEMENTE * 17 + rodada)
            val n = rnd.nextInt(1, 10)
            val inicios = ArrayList<Long>()
            var t = base
            repeat(n) { inicios += t; t += rnd.nextLong(1, 5 * 60) * min }
            val xml = "<tv>" + inicios.mapIndexed { i, ini ->
                "<programme channel=\"a\" start=\"${fmt(ini)}\"><title>P$i</title></programme>"
            }.joinToString("") + "</tv>"
            val lidos = ler(xml)
            assertEquals("rodada=$rodada", n, lidos.size)
            lidos.forEachIndexed { i, p ->
                assertEquals("P$i", p.titulo)
                assertTrue("fim>inicio rodada=$rodada i=$i", p.fim > p.inicio)
                if (i < n - 1) {
                    // termina no próximo, no máximo 6 h depois (teto do buraco)
                    assertEquals("rodada=$rodada i=$i", minOf(inicios[i + 1], inicios[i] + 6 * h), p.fim)
                } else assertEquals(inicios[i] + h, p.fim)
            }
        }
    }

    @Test
    fun descricaoLongaEhCortadaETituloVazioEhDescartado() {
        val xml = """<tv>
            <programme channel="a" start="20261106000000 +0000" stop="20261106010000 +0000"><title>   </title></programme>
            <programme channel="a" start="20261106010000 +0000" stop="20261106020000 +0000"><title>X</title><desc>${"d".repeat(1000)}</desc></programme>
        </tv>"""
        val l = ler(xml)
        assertEquals(1, l.size)
        assertEquals(Xmltv.MAX_DESCRICAO, l[0].descricao.length)
        assertNotNull(l[0].titulo)
    }
}
