package br.paulo.tvlauncher

import br.paulo.tvlauncher.home.BarraIlha
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Caça r31 (03/12/2026), o que o TalkBack diz da pílula da Ilha:
 * 1. Só o texto da fila mudou (a música seguinte, o timer contando): o leitor dizia a música anterior ou "5:00" com 1:10
 *    na tela, porque lia a contentDescription gravada, que só muda quando a fila muda de estrutura.
 * 2. A HOME que nasce sem fila deixava a pílula muda (nem a hora): o delegado do leitor só entrava com o primeiro evento.
 * A regra pura é testada direto; a montagem da pílula, pelo código.
 */
class IlhaFalaTest {
    private fun ev(t: BarraIlha.Tipo, texto: String) = BarraIlha.Evento(t, texto)

    @Test fun falaAFilaDeAgoraEAHora() {
        assertEquals("14:50", BarraIlha.falaDaPilula(emptyList(), "14:50"))
        assertEquals("Música A. 14:50", BarraIlha.falaDaPilula(listOf(ev(BarraIlha.Tipo.TOCANDO, "Música A")), "14:50"))
        assertEquals("4:32. Música A. 14:50",
            BarraIlha.falaDaPilula(listOf(ev(BarraIlha.Tipo.TIMER, "4:32"), ev(BarraIlha.Tipo.TOCANDO, "Música A")), "14:50"))
        // Evento sem texto não vira ". 14:50"
        assertEquals("14:50", BarraIlha.falaDaPilula(listOf(ev(BarraIlha.Tipo.TOCANDO, "")), "14:50"))
    }

    @Test fun mudancaSoDeTextoMudaAFala() {
        val a = listOf(ev(BarraIlha.Tipo.TIMER, "5:00"))
        val b = listOf(ev(BarraIlha.Tipo.TIMER, "1:10"))
        assertTrue("o caso do defeito: mesma estrutura, texto novo", BarraIlha.mesmaEstrutura(a, b))
        assertEquals("1:10. 14:50", BarraIlha.falaDaPilula(b, "14:50"))
    }

    // A montagem fica em HomeIsland.kt e a atualização em HomeIslandUpdate.kt (refatoração G, 08/12/2026): lidas juntas.
    private val ilha get() = CodeSource.file("HomeIsland.kt").readText() + "\n" + CodeSource.file("HomeIslandUpdate.kt").readText()

    /** O corpo de uma função, do cabeçalho até a próxima função de topo. */
    private fun corpo(cabecalho: String): String {
        val i = ilha.indexOf(cabecalho)
        assertTrue("não achei '$cabecalho'", i >= 0)
        val fim = Regex("\n(internal |private )?fun ").find(ilha, i + cabecalho.length)?.range?.first ?: ilha.length
        return ilha.substring(i, fim)
    }

    @Test fun leitorDaPilulaEntraNaMontagemELeAFilaAtual() {
        val montar = corpo("fun MainActivity.montarIlha(")
        val i = montar.indexOf("falaNaHora(pilula)")
        assertTrue("montarIlha instala o que o leitor diz da pílula, antes da primeira fila", i >= 0)
        assertTrue("antes do primeiro atualizarIlha()", i < montar.lastIndexOf("atualizarIlha()"))
        val fala = montar.substring(i).lineSequence().first()
        assertTrue("lê a fila atual", fala.contains("BarraIlha.falaDaPilula(ilha.fila"))
        assertFalse("não lê a descrição gravada", fala.contains("contentDescription"))
        assertFalse("só um lugar instala o delegado da pílula", corpo("fun MainActivity.atualizarIlha(").contains("falaNaHora(pilula)"))
    }
}
