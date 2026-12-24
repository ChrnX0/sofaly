package br.paulo.tvlauncher.weather

import android.content.Context
import br.paulo.tvlauncher.TvNotice
import br.paulo.tvlauncher.alarm.NaoPerturbe
import br.paulo.tvlauncher.alarm.NaoPerturbeTv
import br.paulo.tvlauncher.home.IconeLinha

/**
 * O cartão dos três avisos do tempo (chuva, temperatura, alerta oficial). Eles são conferidos a cada 30 min e insistem até
 * APARECER na tela: num filme ou num jogo o cartão não aparece, só entra na central de avisos. Antes cada nova tentativa
 * punha outra linha igual na central (e, na chuva, outro push no celular): um filme de 2 h virava 4 avisos iguais.
 */
internal object AvisoDoTempo {
    /**
     * [repetido] = este mesmo aviso já entrou na central: só falta a tela. Aí ele não entra de novo, e enquanto o Não
     * perturbe estiver segurando nem tenta (aviso fora da central passa por cima do Não perturbe, ver AvisoTv.mostrar).
     */
    fun mostrar(ctx: Context, titulo: String, texto: String, segundos: Int, icone: IconeLinha.Tipo, repetido: Boolean = false,
                prioridade: NaoPerturbe.Tipo = NaoPerturbe.Tipo.COMUM): TvNotice.Result {
        if (repetido && !NaoPerturbe.passa(prioridade) && NaoPerturbeTv.motivoAgora(ctx) != null) return TvNotice.Result.DROPPED
        return TvNotice.show(ctx, titulo, texto, segundos, sound = false, keepIfScreenOff = false, icon = IconeLinha(icone),
            history = !repetido, priority = prioridade)
    }
}
