package br.paulo.tvlauncher.home

import br.paulo.tvlauncher.family.ControleParental
import br.paulo.tvlauncher.player.Canal
import br.paulo.tvlauncher.player.Programa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Regras dos avisos de canal da ilha: volta ao canal (BACK sem barreira) e "Começa em X min" (15/12/2026). */
class IlhaCanalTest {
    private val min = 60_000L
    private val agora = 1_000_000_000_000L
    private val livre = ControleParental.Regras()

    private fun canal(id: String, guia: String = "g$id", grupo: String = "") =
        Canal(id = id, nome = "Canal $id", numero = 1, grupo = grupo, url = "http://x/$id", guiaId = guia)

    private fun prog(guia: String, emMin: Long, titulo: String = "Jogo") =
        Programa(guiaId = guia, inicio = agora + emMin * min, fim = agora + (emMin + 60) * min, titulo = titulo)

    @Test fun voltaSoDentroDeDoisMinutosEDoMesmoCanal() {
        assertTrue(IlhaCanal.voltaValida("a", agora, "a", agora))
        assertTrue(IlhaCanal.voltaValida("a", agora - 2 * min, "a", agora))
        assertFalse(IlhaCanal.voltaValida("a", agora - 2 * min - 1, "a", agora))
        assertFalse(IlhaCanal.voltaValida("a", agora, "b", agora))
        assertFalse(IlhaCanal.voltaValida("", agora, "", agora))
        // relógio voltou para trás: não oferece
        assertFalse(IlhaCanal.voltaValida("a", agora + 1, "a", agora))
    }

    @Test fun candidatosFavoritosPrimeiroSemRepetirESemOcultoBloqueadoOuSemGuia() {
        val canais = listOf(canal("1"), canal("2"), canal("3", grupo = "Adulto"), canal("4", guia = ""), canal("5"), canal("6", grupo = "Escondido"))
        val parental = ControleParental.Regras(ligado = true, grupos = setOf("Adulto"))
        val r = IlhaCanal.candidatos(canais, favoritos = setOf("5", "3"), recentes = listOf("2", "5", "4", "6", "1"),
            ocultas = setOf("Escondido"), parental = parental)
        assertEquals(listOf("5", "2", "1"), r.map { it.id })
        assertEquals(listOf("5"), IlhaCanal.candidatos(canais, setOf("5"), listOf("2"), emptySet(), livre, max = 1).map { it.id })
        assertTrue(IlhaCanal.candidatos(emptyList(), setOf("1"), listOf("1"), emptySet(), livre).isEmpty())
    }

    @Test fun avisoSoNaJanelaDeDezMinutosOMaisCedoESemDispensado() {
        val a = canal("a"); val b = canal("b")
        val guia = mapOf(
            a to listOf(prog("ga", 0, "Agora"), prog("ga", 8, "Novela"), prog("ga", 30, "Depois")),
            b to listOf(prog("gb", 4, "Jogo"), prog("gb", 11, "Longe")),
        )
        val aviso = IlhaCanal.proximoAviso(listOf(a, b), { guia[it].orEmpty() }, agora, emptySet())!!
        assertEquals("b", aviso.canal.id); assertEquals("Jogo", aviso.programa.titulo)
        // dispensado o jogo, sobra a novela
        val dispensados = setOf(IlhaCanal.chave("b", agora + 4 * min))
        assertEquals("Novela", IlhaCanal.proximoAviso(listOf(a, b), { guia[it].orEmpty() }, agora, dispensados)!!.programa.titulo)
        // exatamente 10 min entra; programa já começado ou sem título não
        assertEquals("X", IlhaCanal.proximoAviso(listOf(a), { listOf(prog("ga", 10, "X")) }, agora, emptySet())!!.programa.titulo)
        assertNull(IlhaCanal.proximoAviso(listOf(a), { listOf(prog("ga", 0, "Agora"), prog("ga", 5, "  ")) }, agora, emptySet()))
        assertNull(IlhaCanal.proximoAviso(emptyList(), { emptyList() }, agora, emptySet()))
    }

    @Test fun minutosArredondaParaCimaENuncaZero() {
        assertEquals(10, IlhaCanal.minutosFaltam(agora + 9 * min + 10_000, agora))
        assertEquals(5, IlhaCanal.minutosFaltam(agora + 5 * min, agora))
        assertEquals(1, IlhaCanal.minutosFaltam(agora + 1, agora))
        assertEquals(1, IlhaCanal.minutosFaltam(agora, agora))
    }

    @Test fun dispensarGuardaAChaveEDescartaAsVelhas() {
        val velha = IlhaCanal.chave("a", agora - 7 * 60 * min)
        val recente = IlhaCanal.chave("a", agora - 60 * min)
        val nova = IlhaCanal.chave("b", agora + 5 * min)
        assertEquals(setOf(recente, nova), IlhaCanal.dispensar(setOf(velha, recente, "lixo"), nova, agora))
    }
    // Revisão v501551: a HOME volta antes do onStop do player gravar a saída; as releituras pegam a gravação
    // em poucos segundos, sempre dentro da janela de volta (e não no tique de 60 s).
    @Test fun releiturasCedoCrescentesEDentroDaJanela() {
        val r = IlhaCanal.RELEITURAS_MS
        assertTrue(r.isNotEmpty() && r[0] in 1..2_000L)
        assertTrue(r.toList() == r.sorted())
        assertTrue(r.all { it < IlhaCanal.JANELA_VOLTA_MS })
    }
}
