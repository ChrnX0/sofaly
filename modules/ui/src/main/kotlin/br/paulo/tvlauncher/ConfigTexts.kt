package br.paulo.tvlauncher

import br.paulo.tvlauncher.privilege.Confirmacoes
import br.paulo.tvlauncher.privilege.Debloat
import br.paulo.tvlauncher.resources.R

/*
 * Textos das Configurações que vêm de objetos puros (Confirmacoes, Debloat), no idioma da TV. Saíram da
 * ConfigLauncherActivity (refatoração G, fase 5, 09/12/2026), sem mudança de comportamento.
 */

/** Confirmacoes é puro (testado na JVM, também usado pelo painel): o texto da tela vem daqui, no idioma da TV. */
internal fun ConfigLauncherActivity.tituloAcao(a: Confirmacoes.Acao): String = getString(ConfirmacoesTv.tituloRes(a))
internal fun ConfigLauncherActivity.explicaAcao(a: Confirmacoes.Acao): String = getString(ConfirmacoesTv.explicacaoRes(a))
internal fun ConfigLauncherActivity.rotuloModo(m: Confirmacoes.Modo): String = getString(ConfirmacoesTv.modoRes(m))

/** Nome e "o que se perde" da limpeza (Debloat.LISTA guarda o português; nome de marca fica como está). */
internal fun ConfigLauncherActivity.nomeDebloat(i: Debloat.Item): String = when (i.pacote) {
    "com.google.android.videos" -> getString(R.string.cl_db_videos)
    "com.google.android.tvrecommendations" -> getString(R.string.cl_db_recom)
    else -> i.nome
}

internal fun ConfigLauncherActivity.perdeDebloat(i: Debloat.Item): String = when (i.pacote) {
    "com.google.android.marvin.talkback" -> getString(R.string.cl_db_talkback_perde)
    "com.google.android.videos" -> getString(R.string.cl_db_videos_perde)
    "com.google.android.youtube.tvkids" -> getString(R.string.cl_db_kids_perde)
    "com.google.android.play.games" -> getString(R.string.cl_db_games_perde)
    "com.google.android.tvrecommendations" -> getString(R.string.cl_db_recom_perde)
    // Ideia 70: item da comunidade traz o português e, se houver, o inglês.
    else -> if (resources.configuration.locales[0].language == "pt") i.perde else i.perdeEn ?: i.perde
}
