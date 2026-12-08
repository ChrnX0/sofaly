package br.paulo.tvlauncher.cast

import br.paulo.tvlauncher.cast.CastFailure.Kind
import org.junit.Assert.assertEquals
import org.junit.Test

class CastFailureTest {
    @Test fun semRedeDaCasaECulpaDestaTv() {
        assertEquals(Kind.SEM_REDE_DA_CASA, CastFailure.of("SEM_REDE_DA_CASA", false))
    }

    @Test fun aparelhoQueRespondeuMasNaoTocouNaoCulpaARede() {
        for (m in listOf("ERROR", "CLOSED", "LOAD_FAILED", "mídia não carregou", "app não subiu no aparelho"))
            assertEquals(m, Kind.NAO_TOCOU, CastFailure.of(m, tocouAntes = false))
    }

    @Test fun conexaoQueCaiuDepoisDeTocarEQueda() {
        for (m in listOf("sem resposta do aparelho", "aparelho encerrou a conexão", "falha ao enviar: Broken pipe"))
            assertEquals(m, Kind.CAIU, CastFailure.of(m, tocouAntes = true))
    }

    @Test fun naoConectarAntesDeTocarMantemOTextoDaRede() {
        for (m in listOf("failed to connect to /192.168.1.5:8009", "aparelho sem certificado Cast reconhecido", "sem resposta do aparelho"))
            assertEquals(m, Kind.NAO_ALCANCOU, CastFailure.of(m, tocouAntes = false))
    }

    @Test fun erroDoReceptorDepoisDeTocarContaComoNaoTocou() {
        assertEquals(Kind.NAO_TOCOU, CastFailure.of("ERROR", tocouAntes = true))
    }

    @Test fun situacaoParaPainelECelular() {
        assertEquals("sem_rede", CastFailure.situacao(CastFailure.Kind.SEM_REDE_DA_CASA))
        assertEquals("falhou", CastFailure.situacao(CastFailure.Kind.NAO_ALCANCOU))
        assertEquals("perdeu", CastFailure.situacao(CastFailure.Kind.CAIU))
        assertEquals("nao_tocou", CastFailure.situacao(CastFailure.Kind.NAO_TOCOU))
    }
}
