package br.paulo.onetv.celular

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Fim do envio: cada código tem o seu texto; "demorou" não pode cair em "a TV não conseguiu" (o arquivo pode ter chegado). */
class EnviarTextoFinalTest {
    @Test fun demorouTemTextoProprio() {
        assertEquals(R.string.cel_enviar_demorou, EnviarActivity.textoFinal(ApiTv.DEMOROU))
        assertNotEquals(R.string.cel_ctrl_recusou, EnviarActivity.textoFinal(ApiTv.DEMOROU))
    }

    @Test fun osOutrosCodigosNaoMudaram() {
        assertEquals(R.string.cel_enviar_pronto, EnviarActivity.textoFinal(200))
        assertEquals(R.string.cel_ctrl_entrar, EnviarActivity.textoFinal(401))
        assertEquals(R.string.cel_ctrl_sem_tv, EnviarActivity.textoFinal(0))
        assertEquals(R.string.cel_ctrl_cert_novo, EnviarActivity.textoFinal(ApiTv.CERTIFICADO_TROCOU))
        assertEquals(R.string.cel_enviar_sem_espaco, EnviarActivity.textoFinal(507))
        assertEquals(R.string.cel_enviar_tipo, EnviarActivity.textoFinal(415))
        assertEquals(R.string.cel_ctrl_recusou, EnviarActivity.textoFinal(500))
    }
}
