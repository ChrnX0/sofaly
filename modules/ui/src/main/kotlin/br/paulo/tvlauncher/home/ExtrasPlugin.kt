package br.paulo.tvlauncher.home

import android.content.Context
import br.paulo.tvlauncher.BuildConfig

/**
 * Plugin "Sofaly Extras" (16/11/2026, decisão da venda nº 4): um APP SEPARADO (módulo :extras, pacote [PACOTE]), grátis,
 * baixado no site por escolha da pessoa. O app da Play não aponta para ele e, desde 08/12/2026, não o reconhece: na build
 * da Play [autorizado] é sempre falso (um APK de fora não liga função dentro do app da loja; riscos-play-completo.md item 17). Ele traz de volta o que a Play não aceita
 * DENTRO do app: hoje, o aviso automático "a TV não foi ligada hoje" (ideia 79). O plugin não tem acessibilidade nem
 * leitor de notificações (o Play Protect barra APK de fora com isso).
 *
 * Confiança: o plugin também é um plugin de cartão (PluginCartao), então só vale depois do OK do dono com PIN em
 * Configurações › Tela inicial › Plugins, preso ao certificado daquele momento ([autorizado]). A conversa é pelo
 * [ExtrasProvider] (ContentProvider.call): o plugin pergunta o estado e pede a conferência; quem decide e manda o aviso
 * continua sendo o launcher, com a mesma regra e o mesmo consentimento da pessoa, dado na TV.
 */
object ExtrasPlugin {
    const val PACOTE = "tv.sofaly.extras"
    const val METODO_ESTADO = "estado"
    const val METODO_NAO_LIGOU = "conferir_nao_ligou"

    /** O plugin está instalado e o dono deu o OK (pacote + certificado). Na build da Play, nunca. */
    fun autorizado(ctx: Context): Boolean = !BuildConfig.PLAY && runCatching { PluginsTv.permitido(ctx, PACOTE) }.getOrDefault(false)
}
