package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guia sem abrir a TV ao vivo (Sala, v490854, 07/12/2026: 2.414 canais e "0 títulos do guia"). Só o player baixava o
 * guia; com a TV parada na HOME, "Hoje na TV", "Meu time" e "Próximo jogo" ficavam vazios. Prende que a manutenção da
 * madrugada e a HOME pedem o guia, e que o pedido só baixa quando ele está velho.
 */
class GuiaSemAbrirOPlayerTest {
    @Test fun amanutencaoDaMadrugadaAtualizaOGuia() {
        val f = CodeSource.file("ManutencaoNoturna.kt").readText()
        val rede = f.substringAfter("private fun rede(").substringBefore("private fun idades(")
        assertTrue(rede.contains("PlayerCarga.guiaEmSegundoPlano(app)"))
    }

    @Test fun aHomePedeOGuiaAoVoltarParaAFrente() {
        val onResume = CodeSource.file("HomeResumePause.kt").readText().substringAfter("internal fun MainActivity.voltarAFrente()").substringBefore("internal fun MainActivity.sairDaFrente()")   // o corpo do onResume (HomeResumePause)
        assertTrue(onResume.contains("atualizarGuiaNoFundo()"))
    }

    @Test fun opedidoSoBaixaComGuiaVelhoEForaDaThreadDaTela() {
        val f = CodeSource.file("PlayerCarga.kt").readText()
        val corpo = f.substringAfter("fun guiaEmSegundoPlano(").substringBefore("fun guiaVelho(")
        assertTrue(corpo.contains("!guiaVelho(ctx)"))
        assertTrue(corpo.contains("temContas(ctx)"))
        // O limite de tamanho do download continua valendo (150 MB lidos em fluxo, 150 mil programas).
        assertTrue(f.contains("MAX_GUIA = 150L * 1024 * 1024"))
        assertTrue(CodeSource.file("PlayerGuia.kt").readText().contains("MAX_PROGRAMAS_BANCO = 150_000"))
    }
}
