package br.paulo.tvlauncher.settings

import android.content.Context
import br.paulo.tvlauncher.Fundo
import br.paulo.tvlauncher.panel.PainelExtras
import br.paulo.tvlauncher.privilege.ExtrasDO

/**
 * O efeito colateral de cada chave de [Extras] ligada ou desligada pela TV ([Extras.alternar], ligado no CoreHooks;
 * ideia 46, antes isso ficava dentro da ExtrasActivity). O rótulo de cada chave mora no [Extras] (:core).
 */
object ExtrasTv {
    /** Depois que [Extras.alternar] mudou o valor de [c]. */
    fun efeitos(app: Context, c: Extras.Chave) {
        when (c) {
            Extras.Chave.FILTRO_NOTURNO -> FiltroNoturno.avaliar()
            Extras.Chave.JANELA_OTA, Extras.Chave.TRAVAR_CRITICOS, Extras.Chave.DIARIO_DNS ->
                Fundo.rodar { ExtrasDO.aplicar(app) }   // chamadas do DO fora da thread da tela
            else -> PainelExtras.aoMudar(app, c)
        }
    }
}
