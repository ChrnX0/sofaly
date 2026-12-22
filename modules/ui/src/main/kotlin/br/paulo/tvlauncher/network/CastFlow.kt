package br.paulo.tvlauncher.network

import br.paulo.tvlauncher.safeSummary
import android.app.Activity
import android.content.Context
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.cast.CastDevice
import br.paulo.tvlauncher.cast.CastFailure
import br.paulo.tvlauncher.cast.CastSession
import br.paulo.tvlauncher.resources.R

/**
 * O caminho do botão "Transmitir para a TV", igual em toda tela (player, rádio, depois fotos): procura, escolhe, envia,
 * avisa e devolve o som/imagem a esta TV se falhar ou parar.
 * Porquê: o roteiro (achar aparelho, lista, avisos, voltar a tocar aqui) já estava no player; copiá-lo em cada tela
 * deixaria um texto ou um "voltar a tocar" esquecido em alguma.
 * Para quê: cada tela só diz o que transmitir ([CastSession.Job]), como avisar e como pausar/retomar o que toca aqui.
 * Como: usa [CastToTv] (conexão e pinos) e a lista padrão [Estilo.lista]; as chamadas de volta rodam na thread da tela.
 * Liga com: PlayerOptions (canal ao vivo), RadioActivity (rádio), [br.paulo.tvlauncher.cast.CastPlan] (quem monta o Job).
 */
object CastFlow {
    /**
     * [aviso] mostra um texto curto na tela de quem chamou; [pausarAqui] silencia o que toca nesta TV ao começar a enviar;
     * [voltarAqui] retoma aqui quando a transmissão falha ou o dono manda parar.
     */
    /** O texto da falha: identidade trocada, rede desta TV, queda no meio, aparelho que não tocou ou (o resto) aparelho que não se alcançou. */
    fun textoDaFalha(ctx: Context, falha: CastSession.State.Failed, identidadeMudou: Boolean, tocouAntes: Boolean, aparelho: String): String = ctx.getString(when {
        identidadeMudou -> R.string.cast_identidade
        else -> when (CastFailure.of(falha.reason, tocouAntes)) {
            CastFailure.Kind.SEM_REDE_DA_CASA -> return ctx.getString(R.string.cast_sem_rede)
            CastFailure.Kind.CAIU -> R.string.cast_perdeu
            CastFailure.Kind.NAO_TOCOU -> R.string.cast_nao_tocou
            CastFailure.Kind.NAO_ALCANCOU -> R.string.cast_falhou
        }
    }, aparelho)

    fun parar(act: Activity, aviso: (String) -> Unit, voltarAqui: () -> Unit) {
        CastToTv.parar(); voltarAqui(); aviso(act.getString(R.string.cast_parou))
    }

    fun transmitir(act: Activity, job: CastSession.Job, aviso: (String) -> Unit, pausarAqui: () -> Unit, voltarAqui: () -> Unit) {
        aviso(act.getString(R.string.cast_buscando))
        CastToTv.procurar(act) { aparelhos ->
            act.runOnUiThread {
                // Tela fechada durante a busca: o arquivo publicado para este envio não tem mais quem o busque.
                if (act.isFinishing || act.isDestroyed) { CastFiles.fechar(); return@runOnUiThread }
                if (aparelhos.isEmpty()) { CastFiles.fechar(); aviso(act.getString(R.string.cast_nenhuma)); return@runOnUiThread }
                var escolheu = false
                Estilo.lista(act, act.getString(R.string.cast_escolha), aparelhos.map { it.name }, aoFechar = {
                    // Fechou a lista sem escolher: o arquivo publicado para este envio (porta e ficha abertas na rede) não tem mais quem o busque.
                    if (!escolheu) CastFiles.fechar()
                }) { i ->
                    escolheu = true
                    enviar(act, aparelhos[i], job, aviso, pausarAqui, voltarAqui)
                }
            }
        }
    }

    /** Arquivo desta TV (foto, vídeo, áudio): publica pela rede da casa e segue o mesmo roteiro. Avisa se não há rede. */
    fun transmitirArquivo(act: Activity, f: java.io.File, aviso: (String) -> Unit, pausarAqui: () -> Unit, voltarAqui: () -> Unit) {
        val job = runCatching { CastFiles.paraJob(f) }.getOrNull() ?: run { aviso(act.getString(R.string.cast_nao_da)); return }
        transmitir(act, job, aviso, { pausarAqui() }, { voltarAqui() })
    }

    private fun enviar(act: Activity, d: CastDevice, job: CastSession.Job, aviso: (String) -> Unit, pausarAqui: () -> Unit, voltarAqui: () -> Unit) {
        aviso(act.getString(R.string.cast_enviando, d.name))
        pausarAqui()
        var tocou = false
        // Se o envio nem sai (erro ao começar), o som desta TV já foi pausado: volta a tocar aqui e avisa, em vez de ficar mudo e calado.
        try { CastToTv.enviar(act, d, job) { st, identidadeMudou ->
            act.runOnUiThread {
                if (act.isFinishing || act.isDestroyed) return@runOnUiThread
                when {
                    st is CastSession.State.Playing && !tocou -> { tocou = true; aviso(act.getString(R.string.cast_tocando, d.name)) }
                    // Acabou do lado de lá (terminou, alguém fechou na outra TV ou outro app tomou o aparelho): volta a tocar aqui.
                    // O "Parar" do menu não passa por aqui (CastToTv.parar esquece a transmissão antes).
                    st == CastSession.State.Ended || st == CastSession.State.Finished -> { voltarAqui(); aviso(act.getString(R.string.cast_parou)) }
                    st is CastSession.State.Failed -> {
                        voltarAqui()
                        aviso(textoDaFalha(act, st, identidadeMudou, tocou, d.name))
                    }
                }
            }
        } } catch (e: Exception) {
            android.util.Log.w("TvLauncher.Cast", "enviar: ${e.safeSummary()}")
            voltarAqui(); aviso(act.getString(R.string.cast_falhou, d.name))
        }
    }
}
