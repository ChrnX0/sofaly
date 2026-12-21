package br.paulo.tvlauncher.player

import android.app.Activity
import android.view.View
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Estilo
import br.paulo.tvlauncher.PlayPolicy
import br.paulo.tvlauncher.TvScreens
import br.paulo.tvlauncher.resources.R

/**
 * Tela vazia de Filmes/Séries (crítica de design 19/11/2026): no lugar do aviso "só vêm de conta Xtream" (jargão, sem
 * saída), o estado vazio padrão do sistema com o que fazer e um botão que leva direto à aba Conta das Configurações,
 * onde a lista de TV é adicionada. [titulo] = "Nenhum filme ainda" / "Nenhuma série ainda".
 * [avisos] = contas com o servidor fora do ar (a mesma faixa [FaixaServidorFora]): quem JÁ tem lista e vê a tela vazia
 * não é mandado "adicionar uma lista"; o texto diz que o servidor não responde e o botão leva à troca de endereço.
 */
fun vazioDoCatalogo(act: Activity, titulo: String, avisos: List<ServidorSaude.Aviso> = emptyList()): View {
    // Versão da Play (PlayPolicy.Power.LIVE_TV_LISTS): lista de TV não existe lá; nada de mandar adicionar uma.
    if (!PlayPolicy.allowed(PlayPolicy.Power.LIVE_TV_LISTS, BuildConfig.PLAY))
        return Estilo.estadoVazio(act, null, titulo, act.getString(R.string.vod_vazio_texto_play))
    avisos.firstOrNull()?.let { a ->
        val trocar = Estilo.botao(act, act.getString(R.string.cl_trocar_endereco)).apply {
            isFocusable = true
            setOnClickListener { FaixaServidorFora.abrirContas(act, a.fonteId) }
        }
        return Estilo.estadoVazio(act, null, titulo, act.getString(R.string.vod_vazio_servidor_fora), trocar)
    }
    val botao = Estilo.botao(act, act.getString(R.string.vod_adicionar_lista)).apply {
        isFocusable = true
        setOnClickListener {
            act.startActivity(TvScreens.intent(act, TvScreens.CONFIG)
                .putExtra(TvScreens.CONFIG_EXTRA_TAB, TvScreens.CONFIG_TAB_ACCOUNT))
        }
    }
    return Estilo.estadoVazio(act, null, titulo, act.getString(R.string.vod_vazio_texto), botao)
}
