package br.paulo.tvlauncher

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * As pílulas da cápsula de avisos do topo (timer, vencimento, jogo, aniversário, lembrete, contagem, sem internet e
 * serviço) moram em HomeAlertPills.kt (refatoração G, 08/12/2026): HomeScreenBuild.kt só chama a montagem, no mesmo
 * ponto de antes. Guarda contra a montagem voltar a se espalhar pelos dois arquivos.
 */
class HomeAlertPillsTest {
    private val montagens = listOf(
        "pilulas.timer = pilula(", "pilulas.vencimento = pilula(", "pilulas.jogo = pilula(", "pilulas.aniversario = pilula(",
        "pilulas.lembreteCasa = pilula(", "pilulas.contagem = pilula(", "semRede.pilula = pilula(", "pilulas.servico = pilula(",
    )

    @Test fun asPilulasDeAvisoMoramNumArquivoSo() {
        val tela = CodeSource.file("HomeScreenBuild.kt").readText()
        val avisos = CodeSource.file("HomeAlertPills.kt").readText()
        montagens.forEach {
            assertTrue("sumiu de HomeAlertPills.kt: $it", it in avisos)
            assertFalse("voltou para HomeScreenBuild.kt: $it", it in tela)
        }
        assertTrue("a montarTela parou de montar as pílulas de aviso", "montarPilulasDeAviso(::lpPilula)" in tela)
    }

    @Test fun semInternetPrimeiroEServicoLogoDepois() {
        val avisos = CodeSource.file("HomeAlertPills.kt").readText()
        assertTrue("Sem internet deixou de ser a primeira da cápsula", "pilulas.avisos.addView(semRede.pilula, 0, lpPilula())" in avisos)
        assertTrue("o status do serviço saiu do 2º lugar", "pilulas.avisos.addView(pilulas.servico, 1, lpPilula())" in avisos)
    }
}
