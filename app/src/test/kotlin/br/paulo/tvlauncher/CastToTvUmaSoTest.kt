package br.paulo.tvlauncher

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Dois celulares mandando ao mesmo tempo (04/12/2026): o painel atende cada pedido numa thread. [CastToTv] guarda UMA
 * transmissão ativa; sem trava, as duas pediam "parar a anterior" (nenhuma) e ambas viravam a ativa, e a primeira
 * ficava tocando na TV sem ninguém que a pudesse parar. Este teste só confere que a trava não foi tirada.
 * Não prova a corrida em si (precisaria de dois envios reais ao mesmo aparelho).
 */
class CastToTvUmaSoTest {
    private val fonte = CodeSource.file("CastToTv.kt").readText()

    @Test fun enviarEPararSaoSincronizados() {
        assertTrue("enviar sem @Synchronized", Regex("@Synchronized\\s+fun enviar\\(").containsMatchIn(fonte))
        assertTrue("parar sem @Synchronized", Regex("@Synchronized\\s+fun parar\\(").containsMatchIn(fonte))
    }

    @Test fun arquivoDaTvSoEPublicadoDepoisDeVerOFormato() {
        val f = CodeSource.file("CastFiles.kt").readText()
        val dentro = f.substringAfter("fun paraJob(nome: String")
        assertTrue("localFileOk deve vir antes de server.publish",
            dentro.indexOf("CastPlan.localFileOk(nome)") in 0 until dentro.indexOf("server.publish("))
    }
}
