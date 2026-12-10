package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fluxos do Cast que terminavam sem aviso e sem soltar o que abriram (09/12/2026): arquivo publicado sem transmissão,
 * serviço de primeiro plano preso e envio que nem saía sem nenhuma resposta. Confere só que as saídas continuam no código.
 */
class CastSemBecoSemSaidaTest {
    private val toTv = CodeSource.file("CastToTv.kt").readText()
    private val flow = CodeSource.file("CastFlow.kt").readText()
    private val agora = CodeSource.file("CastAgora.kt").readText()

    @Test fun semRedeDaCasaFechaOArquivoPublicado() {
        val bloco = toTv.substringAfter("CastFiles.semCredencial(enviado)").substringBefore("app = ctx")
        assertTrue(bloco.contains("CastFiles.fechar()"))
    }

    @Test fun enviarQueFalhaAoComecarSoltaServicoEArquivoEAvisa() {
        val catch = toTv.substringAfter("} catch (e: Exception) {\n            // Criar ou iniciar")
        assertTrue(catch.contains("soltarServico()") && catch.contains("CastFiles.fechar()") && catch.contains("State.Failed"))
    }

    @Test fun buscaSempreDevolveLista() {
        assertTrue(toTv.substringAfter("fun procurar(").contains("catch (e: Exception)"))
    }

    @Test fun telaFechadaDuranteABuscaFechaOArquivo() {
        assertTrue(flow.contains("isDestroyed) { CastFiles.fechar(); return@runOnUiThread }"))
    }

    @Test fun envioQueNemSaiVoltaATocarAquiNosDoisCaminhos() {
        assertTrue(flow.contains("catch (e: Exception)") && flow.substringAfter("catch (e: Exception)").contains("voltarAqui()"))
        assertTrue(agora.contains("catch (e: Exception)") && agora.substringAfter("catch (e: Exception)").contains("c.voltar()"))
    }

    @Test fun fimOuFalhaEsquecemOCandidatoParaPararNaoReligarARadio() {
        assertTrue(agora.contains("State.Finished -> { voltouUmaVez(c)") && agora.contains("State.Failed -> { voltouUmaVez(c)"))
        assertTrue(agora.substringAfter("private fun voltouUmaVez").substringBefore("fun parar").contains("enviado = null"))
        assertTrue(agora.substringAfter("catch (e: Exception)").substringBefore("return JSONObject().put(\"erro\", \"falhou\")").contains("enviado = null"))
    }
}
