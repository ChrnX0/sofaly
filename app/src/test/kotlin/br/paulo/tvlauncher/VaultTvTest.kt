package br.paulo.tvlauncher

import br.paulo.tvlauncher.backup.VaultTv
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cofre na nuvem: o que a TV entende de cada resposta do servidor e do tamanho (regras puras, sem rede). */
class VaultTvTest {
    @Test fun codigosViramResultados() {
        assertEquals(VaultTv.Res.OK, VaultTv.resultadoDe(200))
        assertEquals(VaultTv.Res.OK, VaultTv.resultadoDe(201))
        assertEquals(VaultTv.Res.VAZIO, VaultTv.resultadoDe(404))
        assertEquals(VaultTv.Res.GRANDE, VaultTv.resultadoDe(413))
        assertEquals(VaultTv.Res.LIMITE_DO_DIA, VaultTv.resultadoDe(429))
        assertEquals(VaultTv.Res.INDISPONIVEL, VaultTv.resultadoDe(503))
        assertEquals(VaultTv.Res.RECUSADO, VaultTv.resultadoDe(401))
    }

    @Test fun tamanhoRespeitaOLimiteDoServidor() {
        assertTrue(VaultTv.cabe("a".repeat(1024 * 1024)))
        assertFalse(VaultTv.cabe("a".repeat(1024 * 1024 + 1)))
    }

    @Test fun metaDoServidor() {
        val e = VaultTv.lerMeta("""{"exists":true,"bytes":123,"at":1700000000000}""")
        assertEquals(VaultTv.Res.OK, e.res); assertEquals(123L, e.bytes); assertEquals(1700000000000L, e.em)
        assertEquals(VaultTv.Res.VAZIO, VaultTv.lerMeta("""{"exists":false}""").res)
    }

    @Test fun erroQueNaoEDeRedeNaoEscapa() {
        assertEquals(VaultTv.Res.SEM_REDE to null, VaultTv.proteger { throw java.io.IOException("sem rede") })
        // Antes só IOException era pega: um erro de outro tipo subia até a tela e deixava `rodando = true`.
        assertEquals(VaultTv.Res.RECUSADO to null, VaultTv.proteger { throw IllegalStateException("resposta ilegível") })
        assertEquals(VaultTv.Res.OK to "x", VaultTv.proteger { VaultTv.Res.OK to "x" })
    }
}
