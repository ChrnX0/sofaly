package br.paulo.tvlauncher.player

/**
 * Sala, 08/12/2026: a TV abriu o ao vivo no canal 1 (quebrado no provedor) e ficou parada em "sem sinal" para sempre.
 * Depois que o canal esgotou as tentativas e a reserva, o player não fica esperando: vai para o último canal que
 * tocou nesta tela (avisando com o texto de sempre, "X caiu. Tocando Y no lugar.") ou, sem nenhum, volta de onde veio
 * (HOME). Pura, para o teste provar a regra sem a tela.
 */
object SemSinalFim {
    /** Quanto o aviso "não respondeu" (ou o motivo da conta) fica legível antes de agir. */
    const val ESPERA_MS = 12_000L

    sealed class Destino {
        object Ficar : Destino()
        object Sair : Destino()
        data class Trocar(val canalId: String) : Destino()
    }

    /**
     * @param falhou o canal que está na tela sem sinal
     * @param ultimoQueToca id do último canal que chegou a tocar nesta tela (null = nenhum)
     * @param ultimoLiberado esse canal pode abrir (não está bloqueado pelo controle parental)
     * @param aindaSemSinal a tela ainda é a do canal que falhou, sem vídeo, sem lista/grade aberta e sem gravação
     */
    fun decidir(falhou: String, ultimoQueToca: String?, ultimoLiberado: Boolean, aindaSemSinal: Boolean): Destino = when {
        !aindaSemSinal -> Destino.Ficar
        ultimoQueToca != null && ultimoQueToca != falhou && ultimoLiberado -> Destino.Trocar(ultimoQueToca)
        else -> Destino.Sair
    }
}
