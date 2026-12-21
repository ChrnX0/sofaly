package br.paulo.tvlauncher.player

import android.content.Context
import android.content.Intent
import br.paulo.tvlauncher.BuildConfig
import br.paulo.tvlauncher.Prefs
import br.paulo.tvlauncher.TvScreens

/**
 * Termos antes de cadastrar uma lista de canais ou conta de TV (Play completa, 07/12/2026).
 * Porquê: o Sofaly é um player vazio (não traz lista nenhuma) e a Play derruba players de TV por denúncia de quem tem os
 * direitos; o padrão dos que ficam é dizer, na ficha E dentro do app, que o app não fornece conteúdo e que a pessoa só
 * adiciona o que tem direito de ver (play-loja/riscos-play-completo.md, Anexo 1).
 * Para quê: a pessoa aceita uma vez, de forma afirmativa; sem o "Concordo" nenhuma lista é gravada, por nenhum caminho
 * (tela, painel web, adb), porque a barreira fica em [PlayerArmazem.adicionar]. Fora da Play (Sala e site) vale sempre.
 */
object ListTerms {
    private const val KEY = "list_terms_consent"

    /** Pode cadastrar lista? Fora da Play sempre; na Play, só depois do "Concordo". */
    fun given(ctx: Context): Boolean =
        !BuildConfig.PLAY || ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).getBoolean(KEY, false)

    fun remember(ctx: Context) { ctx.getSharedPreferences(Prefs.LAUNCHER, Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply() }

    /** Abre a tela dos termos. */
    fun ask(ctx: Context) {
        ctx.startActivity(Intent().setClassName(ctx.packageName, TvScreens.className(TvScreens.LIST_TERMS)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
