package br.paulo.tvlauncher.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * TV ao vivo e recusa do provedor (07/12/2026, Sala: todos os canais davam 403 e o player pedia de novo a cada ~10 s,
 * o que agrava um bloqueio passageiro do provedor). 401, 403 e o 512 do Xtream não mudam pedindo de novo: o Media3 não
 * repete ([getRetryDelayMsFor] = TIME_UNSET) e a tela decide ([LiveRecusa]): para, libera a conexão e tenta UMA vez
 * mais depois de [LiveRecusa.ESPERA_MS]. O resto (queda de rede, 5xx) segue as tentativas de sempre.
 */
@OptIn(UnstableApi::class)
class LiveLoadPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
        if (LiveRecusa.recusaFormato(VodLoadPolicy.httpStatus(info.exception))) C.TIME_UNSET else super.getRetryDelayMsFor(info)
}

/** A regra pura da recusa no ao vivo. */
object LiveRecusa {
    /** Quanto esperar antes da única nova tentativa depois de uma recusa. */
    const val ESPERA_MS = 60_000L

    /** 401/403/512: o provedor recusou (conta, limite de conexões, bloqueio). Pedir logo de novo só piora. */
    fun recusa(status: Int?): Boolean = status == 401 || status == 403 || status == 512

    /** A recusa pode ser do formato (`.ts` ou `.m3u8`)? O painel Xtream responde 405 à extensão fora da lista da conta. */
    fun recusaFormato(status: Int?): Boolean = recusa(status) || status == 405

    /** Nova tentativa? Só a 1ª recusa do canal ganha uma; a 2ª encerra com o aviso. [jaTentadas] = canais com uma já feita. */
    fun tentarDeNovo(canalId: String, jaTentadas: MutableSet<String>): Boolean = jaTentadas.add(canalId)
}
